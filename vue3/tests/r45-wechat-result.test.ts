import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView, START_LOCATION, type RouteLocationRaw } from 'vue-router';
import { harness, type Handler, type Reply } from './harness';
import { mountMemory } from './memory-renderer';
import { component, deferred, settle } from './r13-fixture';
import { TOKEN_KEY } from '../src/utils/storage';
import type { Locale } from '../src/types';

const profile = 'GET /system/user/profile', message = 'GET /wechat/getWxBindMsg';
const languages = ['zh-CN', 'en-US'] as const;
const layout = defineComponent({ setup: () => () => h(RouterView) });
const ok = (body: unknown): Handler => () => ({ body });
const route = (id: string, tag = 'one') => ({
  path: '/user/profile', query: { wxBindMsgId: id, tab: tag, keep: ['first', 'second'] }, hash: '#' + tag,
});
const initial = { code: 200, data: { userId: 1, userName: 'operator', nickName: 'original' }, wxBind: false };
const refreshed = { ...initial, wxBind: true };
const cases = ['SUCCESS', 'ZERO', 'MISSING', 'REQUEST_EXPIRED', 'RESULT_EXPIRED', 'CANCEL', 'CONFLICT', 'CROSS_ACCOUNT'] as const;
type Scenario = typeof cases[number];
type Receipt = { code: number; msg: string };
const replay = process.env.R45_RECEIPTS;
const actual: Record<Locale, Record<Scenario, Receipt>> | undefined = replay ? JSON.parse(readFileSync(replay, 'utf8')) : undefined;
function unknownResult(locale: Locale) {
  return locale === 'en-US' ? "We couldn't confirm the WeChat binding result. Check the current binding status in your profile."
    : '无法确认微信绑定结果，请在个人中心查看当前绑定状态。';
}
function receipt(locale: Locale, scenario: Scenario): Receipt {
  const en = locale === 'en-US';
  const expected = { code: scenario === 'SUCCESS' ? 200 : 500, msg: {
    SUCCESS: en ? 'Binding successful' : '绑定成功',
    ZERO: en ? 'Binding failed' : '绑定失败',
    MISSING: unknownResult(locale), RESULT_EXPIRED: unknownResult(locale), CROSS_ACCOUNT: unknownResult(locale),
    REQUEST_EXPIRED: en ? 'The QR code has expired, please click bind again' : '二维码已失效，请重新点击绑定',
    CANCEL: en ? 'You have cancelled authorization or have not obtained authorization information' : '您已取消授权或未获取到授权信息',
    CONFLICT: en ? 'Your WeChat account has already been linked to another account. Please log in and unbind it using WeChat first, and then try again'
      : '您的微信已绑定其他账号，请先使用微信登录解绑后重试',
  }[scenario] };
  if (!actual) return expected;
  assert.deepEqual(actual[locale][scenario], expected);
  return actual[locale][scenario];
}

async function page(locale: Locale, fetch: Handler, getProfile?: Handler, first: RouteLocationRaw = route('a')) {
  const fixture = harness({ token: 'controlled', components: { layout, profile: await component('views/user/profile.vue') } });
  const { s, handlers, router, calls, errors, warnings } = fixture;
  const successes: string[] = [];
  s.ui.success = value => { successes.push(value); };
  handlers.set(message, fetch);
  let profiles = 0;
  handlers.set(profile, config => {
    profiles++;
    return getProfile ? getProfile(config) : { body: profiles === 1 ? initial : refreshed };
  });
  await s.setLanguage(locale);
  await router.push(first);
  let replacements = 0;
  const replace = router.replace.bind(router);
  router.replace = to => { replacements++; return replace(to); };
  const mounted = mountMemory(layout, s);
  mounted.mount();
  await settle();

  function check(name: string, expected: { success?: string; error?: string; profiles: number;
    ids: string[]; replacements: number; path?: string; tag?: string; pending?: string; linked?: boolean }) {
    const location = router.currentRoute.value;
    const messages = calls.filter(call => call.url === '/wechat/getWxBindMsg');
    const ids = messages.map(call => call.params?.wxBindMsgId);
    const typed = messages.every(call => call.method === 'get' && call.headers.get('language') === locale
      && call.headers.has('Authorization') && Object.keys(call.params).length === 1);
    const { path = '/user/profile', tag = 'one', pending, linked = false } = expected;
    const target = route(pending ?? '', tag);
    const query = pending === undefined ? { tab: tag, keep: target.query.keep } : target.query;
    const queryOk = name.startsWith('unmount-') ? location === START_LOCATION
      : path === location.path && location.hash === target.hash
      && JSON.stringify(query) === JSON.stringify(location.query);
    const statusOk = name.startsWith('unmount-') || path !== '/user/profile' || mounted.text().includes(s.t(linked ? 'profile.linked' : 'profile.unlinked'));
    const success = expected.success === undefined ? [] : [expected.success];
    const failure = expected.error === undefined ? [] : [expected.error];
    const matches = JSON.stringify(successes) === JSON.stringify(success) && JSON.stringify(errors) === JSON.stringify(failure);
    // 只记录受控提示和计数。会话数据、地址和标识留在内存比对。
    console.log('R45-PAGE ' + JSON.stringify({ name, locale, source: actual ? 'JVM' : 'fixture',
      successes, errors, warnings: warnings.length, matches, profiles, replacements, lookups: ids.length,
      typed, queryOk, statusOk }));
    assert.deepEqual(successes, success);
    assert.deepEqual(errors, failure);
    assert.deepEqual(warnings, []);
    assert.equal(profiles, expected.profiles);
    assert.equal(replacements, expected.replacements);
    assert.deepEqual(ids, expected.ids);
    assert.ok(typed && statusOk && queryOk);
    assert.ok(calls.every(call => ['/getInfo', '/getRouters', '/app/language/list', '/system/user/profile',
      '/wechat/getWxBindMsg'].includes(call.url ?? '')));
  }
  return { ...fixture, ...mounted, check };
}

const basic = { ids: ['a'], profiles: 1, replacements: 1 };
for (const locale of languages) {
  const malformed: Record<string, unknown> = {
    missingCode: { msg: 'unconfirmed' }, wrongCode: { code: '200', msg: 'unconfirmed' },
    nullCode: { code: null, msg: 'unconfirmed' }, missingMsg: { code: 200 }, blank: { code: 200, msg: '  ' },
    wrongType: { code: 200, msg: ['unconfirmed'] }, text: 'unconfirmed', array: [{ code: 200, msg: 'unconfirmed' }], empty: null,
  };
  for (const [name, body] of Object.entries(malformed)) {
    test('R45 ' + locale + ' ' + name, async () => {
      const p = await page(locale, ok(body));
      try { p.check(name, { ...basic, error: unknownResult(locale) }); } finally { p.unmount(); }
    });
  }
  for (const name of cases) {
    test('R45 ' + locale + ' ' + name, async () => {
      const result = receipt(locale, name);
      const p = await page(locale, ok(result));
      try {
        p.check(name, result.code === 200 ? { ...basic, profiles: 2, success: result.msg, linked: true }
          : { ...basic, error: result.msg });
      } finally { p.unmount(); }
    });
  }
  test('R45 ' + locale + ' network', async () => {
    const p = await page(locale, () => { throw Error('controlled'); });
    try { p.check('network', { ...basic, error: p.s.t('request.network') }); } finally { p.unmount(); }
  });

  test('R45 ' + locale + ' plain', async () => {
    const p = await page(locale, ok(null), undefined, { ...route(''), query: { tab: 'one', keep: ['first', 'second'] } });
    try { p.check('plain', { ids: [], profiles: 1, replacements: 0 }); } finally { p.unmount(); }
  });
  test('R45 ' + locale + ' repeat', async () => {
    const first = deferred<Reply>();
    const p = await page(locale, () => first.promise);
    try {
      await p.router.push(route('a', 'two'));
      first.resolve({ body: receipt(locale, 'SUCCESS') });
      await settle();
      await p.router.push(route('a', 'three'));
      await settle();
      p.check('repeat', { ...basic, profiles: 2, replacements: 2, tag: 'three',
        success: receipt(locale, 'SUCCESS').msg, linked: true });
    } finally { p.unmount(); }
  });

  for (const outcome of ['SUCCESS', 'ZERO'] as const) {
    const old = receipt(locale, outcome), newer = receipt(locale, outcome === 'SUCCESS' ? 'ZERO' : 'SUCCESS');
    for (const order of ['oldFirst', 'newFirst'] as const) {
      const name = order + '-' + outcome;
      test('R45 ' + locale + ' ' + name, async () => {
        const a = deferred<Reply>(), b = deferred<Reply>();
        const p = await page(locale, config => config.params.wxBindMsgId === 'a' ? a.promise : b.promise);
        try {
          await p.router.push(route('b', 'two'));
          await settle();
          if (order === 'oldFirst') {
            a.resolve({ body: old });
            await settle();
            p.check(name + '-pending', { ids: ['a', 'b'], profiles: 1, replacements: 0, tag: 'two', pending: 'b' });
          }
          b.resolve({ body: newer });
          await settle();
          if (order === 'newFirst') {
            a.resolve({ body: old });
            await settle();
          }
          p.check(name, { ...basic, ids: ['a', 'b'], tag: 'two', ...(newer.code === 200
            ? { profiles: 2, success: newer.msg, linked: true } : { error: newer.msg }) });
        } finally { p.unmount(); }
      });
    }

    for (const action of ['leave', 'account', 'otherTab', 'removed', 'unmount'] as const) {
      const name = action + '-' + outcome;
      test('R45 ' + locale + ' ' + name, async () => {
        const a = deferred<Reply>();
        const p = await page(locale, () => a.promise);
        try {
          if (action === 'leave') await p.router.push({ ...route('b', 'two'), path: '/index' });
          if (action === 'account') p.s.user.begin('changed', p.storage);
          if (action === 'otherTab') p.storage.setItem(TOKEN_KEY, 'changed');
          if (action === 'removed') await p.router.push({ ...route('a'), query: { tab: 'one', keep: ['first', 'second'] } });
          if (action === 'unmount') {
            p.unmount();
            // 最后一个应用卸载后，路由器会自行复位，迟到的请求不得再发起导航。
            assert.equal(p.router.currentRoute.value, START_LOCATION);
          }
          await settle();
          a.resolve({ body: old });
          await settle();
          p.check(name, { ids: ['a'], profiles: 1, replacements: 0,
            ...(action === 'leave' ? { path: '/index', tag: 'two', pending: 'b' } : action === 'removed' ? {} : { pending: 'a' }) });
        } finally { if (action !== 'unmount') p.unmount(); }
      });
    }
  }

  for (const label of ['lateRefresh', 'lateRefreshError'] as const) {
    test('R45 ' + locale + ' ' + label, async () => {
      const latest = deferred<Reply>(), refresh = deferred<Reply>();
      let n = 0;
      const p = await page(locale, config => config.params.wxBindMsgId === 'a' ? { body: receipt(locale, 'SUCCESS') }
        : latest.promise, () => ++n === 1 ? { body: initial } : refresh.promise);
      try {
        await p.router.push(route('b', 'two'));
        await settle();
        refresh.resolve(label === 'lateRefresh' ? { body: refreshed } : { body: receipt(locale, 'ZERO') });
        await settle();
        p.check(label, { ids: ['a', 'b'], profiles: 2, replacements: 0, tag: 'two', pending: 'b',
          success: receipt(locale, 'SUCCESS').msg });
        latest.resolve({ body: receipt(locale, 'ZERO') });
        await settle();
        p.check(label + '-finished', { ids: ['a', 'b'], profiles: 2, replacements: 1, tag: 'two',
          success: receipt(locale, 'SUCCESS').msg, error: receipt(locale, 'ZERO').msg });
      } finally { p.unmount(); }
    });
  }
}
