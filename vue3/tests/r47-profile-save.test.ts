import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { isDeepStrictEqual } from 'node:util';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import type { Locale, User } from '../src/types';
import { TOKEN_KEY } from '../src/utils/storage';
import { harness, info, type Reply } from './harness';
import { controlledGlobals, mountMemory, textOf } from './memory-renderer';
import { all, component, deferred, settle, update } from './r13-fixture';

const root = defineComponent({ setup: () => () => h(RouterView) });
const url = '/system/user/profile', path = '/user/profile', binding = '/wechat/getWxBindMsg';
const keys = ['nickName', 'phonenumber', 'email', 'sex'] as const;
type Form = Required<Pick<User, typeof keys[number]>>;
const sample = (name: string, digit: number, sex: string): Form => ({
  nickName: name, phonenumber: String(digit).repeat(11), email: name + '@example.invalid', sex,
});
const initial = sample('initial', 1, '2'), a = sample('submitted', 2, '0'), b = sample('edited', 3, '1');
const normalized = sample('normalized', 4, '2'), newer = sample('newer', 5, '0');
const cleared = { ...a, phonenumber: '', email: '' };
const ok = { body: { code: 200 } };
const failure = { body: { code: 500, msg: 'controlled-failure' } };
function profile(value: Form, wxBind = false) {
  return { body: { code: 200, data: { userId: 1, userName: 'operator', ...value }, wxBind } };
}
type Receipt = { case: string; lang: Locale; http: number; body: { code: number; msg: string }; input: Form };
const r40: Receipt[] = process.env.R40_RECEIPTS ? JSON.parse(readFileSync(process.env.R40_RECEIPTS, 'utf8')).rows : [];
if (process.env.R40_RECEIPTS) assert.equal(r40.length, 10);
const r45 = process.env.R45_RECEIPTS ? JSON.parse(readFileSync(process.env.R45_RECEIPTS, 'utf8')) : undefined;

type View = {
  summary?: Form | null; inline?: string; linked?: boolean; busy?: boolean; retry?: boolean;
  global?: string[]; warnings?: string[]; saved?: number; route?: string;
};

// 挂载真实布局及资料页。请求进入适配器后才放行下一步，日志只记录匹配结果。
async function mount(locale: Locale, scenario: string, wechat: boolean) {
  const layout = await component('layout/index.vue'), page = await component('views/user/profile.vue');
  const { s, router, handlers, calls, errors, warnings, storage } = harness({
    token: 'controlled', components: { layout, profile: page },
  });
  const saved: string[] = [], events: string[] = [], failures: string[] = [];
  const checkpoints: object[] = [], writes: unknown[] = [];
  const puts = [deferred<Reply | 'network'>(), deferred<Reply | 'network'>()], reads = [deferred<Reply>(), deferred<Reply>(), deferred<Reply>()];
  const bound = r45?.[locale].SUCCESS ?? { code: 200, msg: locale === 'en-US' ? 'Binding successful' : '绑定成功' };
  let gets = 0, queries = 0;
  handlers.set('GET ' + url, () => {
    events.push('get' + gets);
    if (++gets === 1) return profile(initial);
    return reads[gets - 2]?.promise ?? failure;
  });
  handlers.set('GET ' + binding, () => { queries++; events.push('wx'); return { body: bound }; });
  handlers.set('PUT ' + url, async config => {
    events.push('put' + writes.length);
    writes.push(JSON.parse(String(config.data)));
    const result = await puts[writes.length - 1]?.promise;
    if (!result || result === 'network') throw new Error('controlled-network');
    return result;
  });
  s.ui.success = message => { saved.push(message); };
  await s.setLanguage(locale);
  await router.push({ path, query: wechat ? { wxBindMsgId: 'same', keep: 'one' } : {}, hash: '#details' });
  Object.assign(s.user.user!, initial);
  const view = mountMemory(root, s);
  view.mount();
  await settle();
  const body = () => all(view.container);
  const formNode = () => body().find(n => n.props.class === 'dialog-form' && typeof n.props.onSubmit === 'function');
  const inputs = () => {
    const node = formNode();
    return node ? all(node).filter(n => typeof n.props['onUpdate:modelValue'] === 'function') : [];
  };
  const retryButtons = () => body().filter(n => n.type === 'button' && textOf(n).trim() === s.t('app.retry'));
  function expect(name: string, value: boolean) { if (!value) failures.push(name); }
  async function edit(next: Form) {
    const fields = inputs();
    expect('editable', fields.length === 4 && fields.every(n => !n.props.disabled && !n.props.readonly));
    fields.forEach((n, i) => { if (n.props.modelValue !== next[keys[i]!]) update(n, next[keys[i]!]); });
    events.push('edit');
    await settle();
  }
  async function submit() {
    const action = formNode()?.props.onSubmit;
    if (typeof action !== 'function') { failures.push('missing-submit'); return; }
    events.push('submit');
    void action({ preventDefault() {} });
    await settle();
  }
  async function release(kind: 'get' | 'put', index: number, result: Reply | 'network') {
    events.push(kind + index + '-reply');
    // 模拟传输失败由适配器抛出，避免未处理的 Promise 拒绝。
    if (kind === 'get') {
      assert.ok(result !== 'network');
      reads[index - 1]!.resolve(result);
    } else puts[index]!.resolve(result);
    await settle();
  }
  async function retry() {
    const action = retryButtons()[0]?.props.onClick;
    if (typeof action !== 'function') { failures.push('missing-retry'); return; }
    events.push('retry');
    void action();
    await settle();
  }
  function check(label: string, form: Form | null, user: Form | null, options: View = {}) {
    const controls = inputs();
    const inputMatches = keys.map((k, i) => form ? controls[i]?.props.modelValue === form[k] : !controls.length);
    const userMatches = keys.map(k => user ? s.user.user?.[k] === user[k] : options.route === '/change-password' ? s.user.user?.[k] === initial[k] : s.user.user === null);
    const header = body().find(n => n.props.class === 'avatar-button');
    const headerOk = user ? !!header && textOf(header).trim() === user.nickName : !header;
    const summary = options.summary === undefined ? user : options.summary;
    const summaryMatches = [s.t('auth.phone'), s.t('profile.email')].map((caption, i) => {
      const item = body().find(n => n.props.label === caption && !all(n).some(c => 'onUpdate:modelValue' in c.props));
      return summary ? !!item && textOf(item).slice(caption.length).trim() === (i ? summary.email : summary.phonenumber) : !item;
    });
    const inline = body().filter(n => n.props.type === 'error' && n.props.title).map(n => n.props.title);
    const inlineOk = isDeepStrictEqual(inline, options.inline ? [options.inline] : []);
    const messagesOk = isDeepStrictEqual(errors, options.global ?? []) && isDeepStrictEqual(warnings, options.warnings ?? [])
      && isDeepStrictEqual(saved, [...(wechat ? [bound.msg] : []), ...Array(options.saved ?? 0).fill(s.t('profile.saved'))]);
    const routeOk = router.currentRoute.value.path === (options.route ?? path);
    const button = body().find(n => n.props['native-type'] === 'submit');
    const controlsOk = (form ? controls.length === 4 && controls.every(n => !n.props.disabled && !n.props.readonly) : !controls.length)
      && (options.busy === undefined || button?.props.loading === options.busy)
      && retryButtons().length === Number(!!options.retry);
    const bindingOk = options.linked === undefined || body().some(n => n.type === 'p'
      && textOf(n).trim() === s.t(options.linked ? 'profile.linked' : 'profile.unlinked'));
    const correct = [...inputMatches, ...userMatches, ...summaryMatches, headerOk, inlineOk, messagesOk, routeOk, controlsOk, bindingOk].every(Boolean);
    const userIsEdit = keys.map(key => s.user.user?.[key] === b[key]);
    const headerIsEdit = !!header && textOf(header).trim() === b.nickName;
    checkpoints.push({ label, userIsEdit, headerIsEdit, inputMatches, userMatches, summaryMatches, headerOk, inlineOk, inline: inline.length,
      global: errors.length, warnings: warnings.length, successes: saved.length, messagesOk, routeOk, controlsOk, bindingOk,
      gets, puts: writes.length, correct });
    expect(label, correct);
  }
  function received(expected: Form, index = 0) {
    expect('put-received-' + index, writes.length === index + 1 && isDeepStrictEqual(writes[index], expected));
  }
  function finish(expected: Form[], count: number) {
    const requests = calls.filter(x => x.url === url || x.url === binding);
    const contract = requests.every(x => x.headers.has('Authorization') && x.headers.get('language') === locale)
      && requests.length === gets + writes.length + queries && queries === Number(wechat);
    const putMatches = expected.map((item, i) => keys.map(k => (writes[i] as Form | undefined)?.[k] === item[k]));
    expect('request-contract', contract);
    expect('request-body', isDeepStrictEqual(writes, expected));
    expect('get-count', gets === count);
    if (wechat) {
      const route = router.currentRoute.value;
      expect('cleanup', route.hash === '#details' && isDeepStrictEqual(route.query, { keep: 'one' }));
    }
    console.log('R47-SAVE ' + JSON.stringify({ scenario, locale, events, checkpoints, queries, gets,
      puts: writes.length, putMatches, contract, failures }));
    assert.deepEqual(failures, []);
  }
  return { s, router, storage, edit, submit, retry, release, check, received, finish, expect, unmount: view.unmount };
}
type Page = Awaited<ReturnType<typeof mount>>;
async function send(p: Page, input = a) {
  await p.edit(input);
  await p.submit();
  p.received(input);
}

for (const locale of ['zh-CN', 'en-US'] as const) {
  function scenario(name: string, run: (p: Page) => Promise<void>, wechat = false) {
    test('R47 ' + locale + ' ' + name, async () => {
      const restore = controlledGlobals();
      try {
        const p = await mount(locale, name, wechat);
        try { await run(p); } finally { p.unmount(); }
      } finally { restore(); }
    });
  }

  for (const mode of ['all', 'nickName', 'phonenumber', 'email', 'sex', 'wechat'] as const) {
    scenario('edit-' + mode, async p => {
      const wx = mode === 'wechat', read = wx ? 2 : 1;
      const later = wx || mode === 'all' ? b : { ...a, [mode]: b[mode] };
      const draft = wx || mode === 'all' ? b : { ...normalized, [mode]: b[mode] };
      p.check('first', initial, initial);
      await send(p);
      p.check('sent', a, initial, { busy: true });
      await p.edit(later);
      p.check('edited', later, initial, { busy: true });
      await p.release('put', 0, ok);
      p.check('confirmed', later, a, { busy: true, saved: 1 });
      await p.release('get', read, profile(normalized, wx));
      if (wx) await p.release('get', 1, profile(initial, false));
      p.check('read', draft, normalized, { busy: false, saved: 1, linked: wx });
      await p.submit();
      p.received(draft, 1);
      await p.release('put', 1, ok);
      await p.release('get', read + 1, profile(draft, wx));
      p.check('second', draft, draft, { busy: false, saved: 2, linked: wx });
      p.finish([a, draft], read + 2);
    }, mode === 'wechat');
  }

  for (const [name, input] of Object.entries({ normal: a, nickname: { ...initial, nickName: a.nickName }, cleared })) {
    scenario(name, async p => {
      await send(p, input);
      await p.release('put', 0, ok);
      p.check('confirmed', null, input, { saved: 1 });
      const server = name === 'normal' ? normalized : input;
      await p.release('get', 1, profile(server));
      p.check('read', server, server, { saved: 1, busy: false });
      p.finish([input], 2);
    });
  }

  scenario('duplicate', async p => {
    await send(p);
    await p.edit(b);
    await p.submit();
    p.received(a);
    await p.release('put', 0, ok);
    await p.release('get', 1, profile(a));
    p.check('single', b, a, { saved: 1, busy: false });
    p.finish([a], 2);
  });

  for (const row of r40.filter(r => r.lang === locale)) {
    scenario('receipt-' + row.case, async p => {
      await send(p, row.input);
      await p.release('put', 0, { status: row.http, body: row.body });
      if (row.body.code === 200) {
        await p.release('get', 1, profile(row.input));
        p.check('receipt-ok', row.input, row.input, { saved: 1 });
        p.finish([row.input], 2);
        return;
      }
      p.check('receipt-error', row.input, initial, { inline: row.body.msg, busy: false });
      await p.edit(b);
      await p.submit();
      p.received(b, 1);
      await p.release('put', 1, ok);
      await p.release('get', 1, profile(b));
      p.check('retried', b, b, { saved: 1, busy: false });
      p.finish([row.input, b], 2);
    });
  }

  const invalid: Record<string, [Reply | 'network', string]> = {
    missing: [{ body: { msg: 'incomplete' } }, 'request.failed'],
    string: [{ body: { code: '200' } }, 'request.failed'],
    empty: [{ body: null }, 'request.failed'],
    blank: [{ body: { code: 500, msg: '  ' } }, 'request.failed'],
    network: ['network', 'request.network'],
    forbidden: [{ status: 403, body: { code: 403 } }, 'request.forbidden'],
  };
  for (const [name, [result, message]] of Object.entries(invalid)) {
    scenario(name, async p => {
      await send(p);
      await p.edit(b);
      await p.release('put', 0, result);
      p.check('rejected', b, initial, { inline: p.s.t(message), busy: false });
      await p.submit();
      p.received(b, 1);
      await p.release('put', 1, ok);
      await p.release('get', 1, profile(b));
      p.check('recovered', b, b, { saved: 1 });
      p.finish([a, b], 2);
    });
  }

  scenario('validation', async p => {
    for (const [key, value, message] of [
      ['nickName', '', 'validation.required'], ['phonenumber', '7', 'validation.phone'], ['email', 'bad', 'validation.email'],
    ] as const) {
      const invalid = { ...a, [key]: value };
      await p.edit(invalid);
      await p.submit();
      p.check(key, invalid, initial, { inline: p.s.t(message), busy: false });
    }
    p.finish([], 1);
  });

  for (const edited of [false, true]) {
    scenario(edited ? 'read-error-draft' : 'read-error', async p => {
      await send(p);
      if (edited) await p.edit(b);
      await p.release('put', 0, ok);
      await p.release('get', 1, failure);
      p.check('read-failed', edited ? b : null, a, { saved: 1, retry: true,
        summary: a, global: edited ? [] : [failure.body.msg] });
      await p.retry();
      await p.release('get', 2, profile(normalized));
      p.check('read-recovered', edited ? b : normalized, normalized, { saved: 1, global: edited ? [] : [failure.body.msg] });
      p.finish([a], 3);
    });
  }


  scenario('edit-readback', async p => {
    await send(p);
    await p.edit({ ...a, nickName: b.nickName });
    await p.release('put', 0, ok);
    await p.edit(b);
    p.check('edited-during-read', b, a, { busy: true, saved: 1 });
    await p.release('get', 1, profile(normalized));
    p.check('retained', b, normalized, { busy: false, saved: 1 });
    await p.submit();
    p.received(b, 1);
    await p.release('put', 1, ok);
    await p.release('get', 2, profile(b));
    p.check('saved', b, b, { saved: 2 });
    p.finish([a, b], 3);
  });

  scenario('business-retry', async p => {
    await send(p);
    await p.edit(b);
    await p.release('put', 0, failure);
    p.check('business-error', b, initial, { inline: failure.body.msg, busy: false });
    await p.submit();
    p.received(b, 1);
    await p.release('put', 1, ok);
    await p.release('get', 1, profile(b));
    p.check('error-cleared', b, b, { saved: 1 });
    p.finish([a, b], 2);
  });

  for (const [name, response] of Object.entries({
    empty: { body: { code: 200, data: null } },
    different: { body: { ...profile(newer).body, data: { ...profile(newer).body.data, userId: 2 } } },
  })) {
    scenario('invalid-read-' + name, async p => {
      await send(p);
      await p.edit(b);
      await p.release('put', 0, ok);
      await p.release('get', 1, response);
      p.check('invalid-read', b, a, { saved: 1, retry: true });
      await p.retry();
      await p.release('get', 2, profile(normalized));
      p.check('read-again', b, normalized, { saved: 1 });
      p.finish([a], 3);
    });
  }

  for (const success of [true, false]) {
    scenario('leave-read-' + (success ? 'success' : 'failure'), async p => {
      await send(p);
      await p.release('put', 0, ok);
      await p.router.push('/index');
      await settle();
      await p.release('get', 1, success ? profile(normalized) : failure);
      p.check('away', null, a, { route: '/index', summary: null, saved: 1 });
      await p.router.push(path);
      await settle();
      await p.release('get', 2, profile(a));
      p.check('reactivated', a, a, { saved: 1, busy: false });
      p.finish([a], 3);
    });
  }

  for (const password of [false, true]) {
    scenario(password ? 'password' : 'unauthorized', async p => {
      await send(p);
      const status = password ? 403 : 401;
      await p.release('put', 0, { status, body: { code: status, needChangePwd: password } });
      p.check('redirect', null, null, { route: password ? '/change-password' : '/login',
        warnings: password ? [] : [p.s.t('request.unauthorized')] });
      p.expect('auth', password ? p.s.user.needChangePwd && p.s.user.user?.nickName === initial.nickName
        : !p.s.user.token && !p.s.user.user);
      p.finish([a], 1);
    });
  }

  for (const change of ['leave', 'return', 'session', 'storage'] as const) {
    for (const success of [true, false]) {
      scenario(change + (success ? '-success' : '-failure'), async p => {
        await send(p);
        if (change === 'storage') p.storage.setItem(TOKEN_KEY, 'other');
        else if (change === 'session') {
          p.s.clearSession();
          p.s.user.begin('next', p.storage);
          p.s.user.apply({ ...info(), user: { ...info().user, ...newer, userId: 2 } }, p.storage);
          p.s.user.menusReady = true;
          await settle();
          await p.release('get', 1, { body: { ...profile(newer).body, data: { ...profile(newer).body.data, userId: 2 } } });
        } else {
          await p.router.push('/index');
          await settle();
          if (change === 'return') { await p.router.push(path); await settle(); }
        }
        await p.release('put', 0, success ? ok : failure);
        if (change === 'leave') p.check('away', null, initial, { route: '/index', summary: null });
        else if (change === 'session') p.check('new-user', newer, newer);
        else p.check('old-response', a, initial, { busy: false });
        p.finish([a], change === 'session' ? 2 : 1);
      });
    }
  }
}
