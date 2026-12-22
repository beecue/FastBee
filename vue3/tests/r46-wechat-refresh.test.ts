import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { isDeepStrictEqual } from 'node:util';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import type { Locale } from '../src/types';
import { harness, type Reply } from './harness';
import { mountMemory, textOf } from './memory-renderer';
import { all, component, componentNode, deferred, settle, update } from './r13-fixture';

const layout = defineComponent({ setup: () => () => h(RouterView) });
const path = '/user/profile', profileUrl = '/system/user/profile', messageUrl = '/wechat/getWxBindMsg';
const other = { tab: 'details', keep: ['first', 'second'] }, hash = '#details';
const callback = { wxBindMsgId: 'same', ...other };
const fields = ['nickName', 'phonenumber', 'email', 'sex'] as const;
type Form = Record<typeof fields[number], string>;
const form = (name: string, number: number, sex: string): Form => ({
  nickName: name, phonenumber: String(number).repeat(11), email: name + '@fixture.invalid', sex,
});
const samples = {
  initial: form('initial', 1, '2'), draft: form('draft', 2, '1'),
  old: form('old', 3, '0'), saved: form('saved', 4, '2'), later: form('later', 5, '1'),
};
type Sample = keyof typeof samples;
function profile(name: Sample, wxBind: boolean | string) {
  return { code: 200, data: { userId: 1, userName: 'operator', ...samples[name] }, wxBind };
}
function identify(value: unknown) {
  return Object.entries(samples).find(([, sample]) => isDeepStrictEqual(sample, value))?.[0] ?? 'other';
}

const source = process.env.R45_RECEIPTS;
type Receipts = Record<Locale, Record<'SUCCESS' | 'ZERO', { code: number; msg: string }>>;
const receipts: Receipts | undefined = source ? JSON.parse(readFileSync(source, 'utf8')) : undefined;
function binding(locale: Locale) {
  const success = { code: 200, msg: locale === 'en-US' ? 'Binding successful' : '绑定成功' };
  const failure = { code: 500, msg: locale === 'en-US' ? 'Binding failed' : '绑定失败' };
  if (!receipts) return { success, failure };
  assert.deepEqual(receipts[locale].SUCCESS, success);
  assert.deepEqual(receipts[locale].ZERO, failure);
  return { success: receipts[locale].SUCCESS, failure: receipts[locale].ZERO };
}

type Step = { name: string; wait: ReturnType<typeof deferred<Reply>> };
function gate(name: string): Step { return { name, wait: deferred<Reply>() }; }
type View = {
  fields: Sample | 'hidden'; linked: boolean | null; summary?: Sample; pending?: boolean;
  retry?: boolean; saveError?: boolean; loading?: boolean;
};

// 每一组固定路由、会话和结果标识。请求到达适配器和主动放行响应分别计序。
async function mountPage(locale: Locale, scenario: string, initial: Reply = { body: profile('initial', false) }) {
  const page = harness({ token: 'controlled', components: { layout, profile: await component('views/user/profile.vue') } });
  const { s, handlers, calls, errors, warnings, router } = page;
  const { success, failure } = binding(locale);
  const query = gate('query'), a = gate('A'), b = gate('B'), c = gate('C');
  const save = gate('save'), retrySave = gate('retrySave');
  const order: string[] = [], notices: string[] = [], bodies: unknown[] = [];
  const reads = [a, b, c], writes = [save, retrySave];
  let count = 0, replacements = 0;
  const wait = (step: Step) => {
    order.push(step.name);
    return step.wait.promise;
  };
  handlers.set('GET ' + profileUrl, () => {
    if (++count === 1) { order.push('initial'); return initial; }
    return wait(reads.shift()!);
  });
  handlers.set('GET ' + messageUrl, () => wait(query));
  handlers.set('PUT ' + profileUrl, config => {
    bodies.push(typeof config.data === 'string' ? JSON.parse(config.data) : config.data);
    return wait(writes.shift()!);
  });
  s.ui.success = text => { notices.push(text); };
  await s.setLanguage(locale);
  await router.push({ path, query: callback, hash });
  const epoch = s.user.epoch, replace = router.replace.bind(router);
  router.replace = to => { replacements++; order.push('replace'); return replace(to); };
  const m = mountMemory(layout, s);
  const root = m.mount();
  await settle();

  const body = () => all(m.container);
  const formNode = () => body().find(node => node.props.class === 'dialog-form' && typeof node.props.onSubmit === 'function');
  const inputs = () => {
    const node = formNode();
    return node ? all(node).filter(item => typeof item.props['onUpdate:modelValue'] === 'function') : [];
  };
  const retryButtons = () => body().filter(node => node.type === 'button' && textOf(node).trim() === s.t('app.retry'));
  const checkpoints: object[] = [];
  const failures: string[] = [];
  function check(label: string, expected: View) {
    const controls = inputs();
    const observed = Object.fromEntries(fields.map((key, i) => [key, controls[i]?.props.modelValue]));
    const visible = controls.length === fields.length && controls.every(n => n.props.disabled !== true && n.props.readonly !== true);
    const values = visible ? identify(observed) : 'hidden';
    const matches = fields.map(key => expected.fields === 'hidden'
      ? !visible : visible && observed[key] === samples[expected.fields][key]);
    const paragraph = body().find(node => node.type === 'p' &&
      [s.t('profile.unlinked'), s.t('profile.linked')].includes(textOf(node).trim()));
    const linked = paragraph ? textOf(paragraph).trim() === s.t('profile.linked') : null;
    const summary = Object.entries(samples).find(([, value]) => m.text().includes(value.email) && m.text().includes(value.phonenumber))?.[0] ?? null;
    const retryCount = retryButtons().length;
    const saveErrors = body().filter(node => node.props.type === 'error' && node.props.title === 'controlled-save-failure');
    const saveError = m.text().includes('controlled-save-failure');
    if (scenario === 'save-retry') assert.equal(saveErrors.length, Number(!!expected.saveError));
    const loading = body().some(node => node.props['aria-label'] === s.t('app.loading'));
    const location = router.currentRoute.value;
    const routeOk = location.path === path && location.hash === hash && isDeepStrictEqual(location.query, expected.pending ? callback : other)
      && replacements === (expected.pending ? 0 : 1);
    const correct = matches.every(Boolean) && linked === expected.linked && routeOk
      && retryCount === Number(!!expected.retry) && saveError === !!expected.saveError && loading === !!expected.loading
      && (expected.summary === undefined || summary === expected.summary);
    if (!correct) failures.push(label);
    checkpoints.push({ label, values, matches, summary, linked, retryCount, saveError, loading, routeOk, correct });
  }
  async function deliver(step: Step, response: unknown) {
    order.push(step.name + '-reply');
    step.wait.resolve({ body: response });
    await settle();
  }
  async function edit() {
    const controls = inputs();
    assert.equal(controls.length, fields.length);
    for (const [index, key] of fields.entries()) update(controls[index]!, samples.draft[key]);
    order.push('edit');
    await settle();
  }
  async function submit() {
    const submit = formNode()?.props.onSubmit;
    if (typeof submit !== 'function') { failures.push('no-submit'); return; }
    const button = all(formNode()!).find(node => node.props['native-type'] === 'submit');
    assert.ok(button && button.props.disabled !== true && !button.props.loading);
    // 调用真实表单，保留 PUT 在途窗口，响应由用例显式释放。
    void submit({ preventDefault() {} });
    await settle();
  }
  async function retry() {
    const button = retryButtons()[0];
    if (!button || typeof button.props.onClick !== 'function') { failures.push('no-retry'); return; }
    order.push('retry');
    void button.props.onClick();
    await settle();
  }
  async function changed(name: 'WeChatBinding' | 'AvatarUpload') {
    const vnode = componentNode(root, name);
    order.push(name);
    vnode.component!.emit(name === 'WeChatBinding' ? 'changed' : 'saved');
    await settle();
  }
  function finish(expected: { order: string; puts?: number; notices?: string[]; errors?: string[] }) {
    const requests = calls.filter(call => [profileUrl, messageUrl].includes(call.url ?? ''));
    const queries = requests.filter(call => call.url === messageUrl);
    const getCount = requests.filter(call => call.url === profileUrl && call.method === 'get').length;
    const puts = expected.puts ?? 0;
    const orderMatches = order.join(' ') === expected.order;
    const putMatches = bodies.length === puts && bodies.every(value => isDeepStrictEqual(value, samples.draft));
    const messagesMatch = isDeepStrictEqual(notices, expected.notices ?? [success.msg])
      && isDeepStrictEqual(errors, expected.errors ?? []) && warnings.length === 0;
    const contract = s.user.epoch === epoch && s.user.user?.userId === 1 && s.user.ownsStorage(s.storage)
      && queries.length === 1 && queries[0]?.method === 'get' && isDeepStrictEqual(queries[0].params, { wxBindMsgId: 'same' })
      && calls.every(call => ['/getInfo', '/getRouters', '/app/language/list', profileUrl, messageUrl].includes(call.url ?? ''))
      && requests.every(call => call.headers.get('language') === locale && call.headers.has('Authorization'))
      && count === getCount && requests.length === getCount + 1 + puts && replacements === 1;
    // 仅输出合成样本的名称、逐字段比对和调用次序。禁止写出请求体和会话头。
    console.log('R46-REFRESH ' + JSON.stringify({ scenario, locale, order, orderMatches, messagesMatch, contract,
      getCount, queries: queries.length, puts: bodies.map(identify), putMatches, replacements,
      successes: notices.length, errors: errors.length, checkpoints, failures }));
    assert.deepEqual(failures, []);
    assert.ok(putMatches && messagesMatch && orderMatches && contract);
  }
  return { ...m, s, check, edit, submit, changed, retry, finish, deliver, success, failure, query, a, b, c, save, retrySave };
}

type Mounted = Awaited<ReturnType<typeof mountPage>>;
const draft: View = { fields: 'draft', linked: false, summary: 'initial' };
const saved: View = { fields: 'saved', linked: true, summary: 'saved' };
const old = profile('old', false);
const empty = { code: 200, data: null, wxBind: false };
const failed = { code: 500, msg: 'controlled-read-failure' };
const ok = { code: 200 };
const bReply = profile('saved', true);
const begin = 'initial query query-reply A';
async function finishSave(p: Mounted) {
  await p.submit();
  await p.deliver(p.save, ok);
  await p.deliver(p.b, bReply);
  p.check('after-save', saved);
}

for (const locale of ['zh-CN', 'en-US'] as const) {
  function scenario(name: string, run: (p: Mounted) => Promise<void>, initial?: Reply) {
    test('R46 ' + locale + ' ' + name, async () => {
      const p = await mountPage(locale, name, initial);
      try { await run(p); } finally { p.unmount(); }
    });
  }

  for (const when of ['query', 'refresh']) {
    scenario('edit-' + when, async p => {
      const early = when === 'query';
      if (early) await p.edit();
      await p.deliver(p.query, p.success);
      if (!early) await p.edit();
      p.check('editing', { ...draft, pending: true });
      await p.deliver(p.a, profile('old', early ? true : 'true'));
      p.check('after-A', { ...draft, linked: true });
      await finishSave(p);
      p.finish({ order: (early ? 'initial query edit query-reply A' : begin + ' edit') + ' A-reply replace save save-reply B B-reply',
        puts: 1, notices: [p.success.msg, p.s.t('profile.saved')] });
    });
  }

  scenario('normal', async p => {
    await p.deliver(p.query, p.success);
    await p.deliver(p.a, profile('initial', true));
    p.check('after-A', { fields: 'initial', linked: true, summary: 'initial' });
    p.finish({ order: begin + ' A-reply replace' });
  });

  scenario('query-failed', async p => {
    await p.edit();
    await p.deliver(p.query, p.failure);
    p.check('rejected', draft);
    p.finish({ order: 'initial query edit query-reply replace', notices: [], errors: [p.failure.msg] });
  });

  for (const [kind, reply] of Object.entries({ old, empty, failed })) {
    scenario('B-first-' + kind, async p => {
      await p.deliver(p.query, p.success);
      await p.edit();
      await p.submit();
      await p.deliver(p.save, ok);
      await p.deliver(p.b, bReply);
      p.check('B-current', { ...saved, pending: true });
      await p.deliver(p.a, reply);
      p.check('A-late', saved);
      p.finish({ order: begin + ' edit save save-reply B B-reply A-reply replace',
        puts: 1, notices: [p.success.msg, p.s.t('profile.saved')] });
    });
    scenario('A-first-' + kind, async p => {
      await p.deliver(p.query, p.success);
      await p.edit();
      await p.submit();
      await p.deliver(p.save, ok);
      await p.deliver(p.a, reply);
      p.check('B-loading', { fields: 'hidden', linked: null, loading: true });
      await p.deliver(p.b, bReply);
      p.check('B-current', saved);
      p.finish({ order: begin + ' edit save save-reply B A-reply replace B-reply',
        puts: 1, notices: [p.success.msg, p.s.t('profile.saved')] });
    });
  }

  scenario('put-pending', async p => {
    await p.deliver(p.query, p.success);
    await p.edit();
    await p.submit();
    await p.deliver(p.a, profile('old', true));
    p.check('while-saving', { ...draft, linked: true });
    await p.deliver(p.save, ok);
    await p.deliver(p.b, bReply);
    p.check('B-current', saved);
    p.finish({ order: begin + ' edit save A-reply replace save-reply B B-reply',
      puts: 1, notices: [p.success.msg, p.s.t('profile.saved')] });
  });

  scenario('save-retry', async p => {
    await p.deliver(p.query, p.success);
    await p.edit();
    await p.submit();
    await p.deliver(p.save, { code: 500, msg: 'controlled-save-failure' });
    p.check('save-rejected', { ...draft, saveError: true, pending: true });
    await p.deliver(p.a, profile('old', true));
    p.check('draft-retained', { ...draft, saveError: true, linked: true });
    await p.submit();
    await p.deliver(p.retrySave, ok);
    await p.deliver(p.b, bReply);
    p.check('saved', saved);
    p.finish({ order: begin + ' edit save save-reply A-reply replace retrySave retrySave-reply B B-reply',
      puts: 2, notices: [p.success.msg, p.s.t('profile.saved')], errors: [] });
  });

  for (const name of ['AvatarUpload', 'WeChatBinding'] as const) {
    scenario(name, async p => {
      await p.deliver(p.query, p.success);
      await p.changed(name);
      await p.deliver(p.b, profile('later', false));
      p.check('B-current', { fields: 'later', linked: false, summary: 'later', pending: true });
      await p.deliver(p.a, profile('old', true));
      p.check('A-late', { fields: 'later', linked: false, summary: 'later' });
      p.finish({ order: begin + ' ' + name + ' B B-reply A-reply replace' });
    }, { body: profile('initial', true) });
  }

  for (const [kind, reply] of Object.entries({ empty, failed, invalid: profile('old', 'invalid') })) {
    scenario('refresh-retry-' + kind, async p => {
      await p.deliver(p.query, p.success);
      await p.edit();
      await p.deliver(p.a, reply);
      p.check('can-retry', { ...draft, retry: true });
      await p.retry();
      await p.deliver(p.b, profile('old', true));
      p.check('retry-updated', { ...draft, linked: true });
      await p.submit();
      await p.deliver(p.save, ok);
      await p.deliver(p.c, bReply);
      p.check('saved', saved);
      p.finish({ order: begin + ' edit A-reply replace retry B B-reply save save-reply C C-reply',
        puts: 1, notices: [p.success.msg, p.s.t('profile.saved')] });
    });
  }

  scenario('retry-then-newer', async p => {
    await p.deliver(p.query, p.success);
    await p.edit();
    await p.deliver(p.a, failed);
    p.check('can-retry', { ...draft, retry: true });
    await p.retry();
    await p.submit();
    await p.deliver(p.save, ok);
    await p.deliver(p.c, bReply);
    await p.deliver(p.b, old);
    p.check('newer-retained', saved);
    p.finish({ order: begin + ' edit A-reply replace retry B save save-reply C C-reply B-reply',
      puts: 1, notices: [p.success.msg, p.s.t('profile.saved')] });
  });

  scenario('normal-load-retry', async p => {
    await p.deliver(p.query, p.success);
    await p.edit();
    await p.submit();
    await p.deliver(p.save, ok);
    await p.deliver(p.b, failed);
    await p.deliver(p.a, profile('old', true));
    p.check('newer-error', { fields: 'hidden', linked: null, retry: true });
    await p.retry();
    await p.deliver(p.c, bReply);
    p.check('newer-recovered', saved);
    p.finish({ order: begin + ' edit save save-reply B B-reply A-reply replace retry C C-reply',
      puts: 1, notices: [p.success.msg, p.s.t('profile.saved')], errors: [failed.msg] });
  });

  scenario('initial-recovery', async p => {
    p.check('initial-error', { fields: 'hidden', linked: null, retry: true, pending: true });
    await p.deliver(p.query, p.success);
    await p.deliver(p.a, profile('later', true));
    p.check('initial-recovered', { fields: 'later', linked: true, summary: 'later' });
    p.finish({ order: begin + ' A-reply replace', errors: [failed.msg] });
  }, { body: failed });

  scenario('initial-error-retry', async p => {
    await p.deliver(p.query, p.success);
    await p.deliver(p.a, empty);
    p.check('full-retry', { fields: 'hidden', linked: null, retry: true });
    await p.retry();
    await p.deliver(p.b, bReply);
    p.check('full-recovered', saved);
    p.finish({ order: begin + ' A-reply replace retry B B-reply', errors: [failed.msg] });
  }, { body: failed });
}
