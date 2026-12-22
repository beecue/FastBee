import assert from 'node:assert/strict';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { MemoryStorage, PASSWORD_FLAG, TOKEN_KEY } from '../src/utils/storage';
import { harness, info, type Handler, type Reply } from './harness';
import { mountMemory, textOf, type MemoryNode } from './memory-renderer';
import { all, click, component, deferred, settle, update } from './r13-fixture';

const read = 'GET /getInfo', menus = 'GET /getRouters', captcha = 'GET /captchaImage';
const link = 'GET /auth/checkBindId/sample', social = 'GET /auth/login/sample', message = 'GET /auth/getErrorMsg/sample';
const login = 'POST /login', bind = 'POST /auth/bind/login';
const target = '/user/profile?tab=test#account', redirect = 'redirect=' + encodeURIComponent(target);
const entries = ['/register', '/login', '/bind', '/auth-redirect'];
const callbacks = { bindId: link, errorId: message, loginId: social };
type Callback = keyof typeof callbacks;
function address(path: string, key: Callback) { return path + '?' + key + '=sample&' + redirect; }
const ok = (body: unknown): Handler => () => ({ body });
const network: Handler = () => { throw Error('offline'); };
const credential = () => ({ username: crypto.randomUUID().slice(0, 8), password: crypto.randomUUID() });
const signed = () => ({ code: 200, token: crypto.randomUUID() });

class IsolatedStorage extends MemoryStorage {
  saved = 0;
  keys = 0;
  removed = 0;
  override setItem(key: string, value: string) {
    if (key === 'fastbee.rememberedLogin') this.saved++;
    if (key === 'fastbee.rememberedLoginKey') this.keys++;
    super.setItem(key, value);
  }
  override removeItem(key: string) {
    if (key === 'fastbee.rememberedLogin') this.removed++;
    super.removeItem(key);
  }
}

async function page(path: string, handlers: Record<string, Handler> = {}, active = true, storage = new IsolatedStorage()) {
  const f = harness({ storage, token: active ? crypto.randomUUID() : undefined, components: {
    register: await component('views/register.vue'), login: await component('views/login.vue'),
    error: await component('views/error.vue'), password: await component('views/change-password.vue'),
  } });
  const initial = f.s.user.token;
  for (const [key, fn] of Object.entries({
    [captcha]: ok({ code: 200, captchaEnabled: false }), [link]: ok({ code: 200, msg: 'sample' }),
    [message]: ok({ code: 500, msg: 'Cancelled' }), [social]: () => ({ body: signed() }), [bind]: () => ({ body: signed() }), [login]: () => ({ body: signed() }),
    ...handlers,
  })) f.handlers.set(key, fn);
  const routes: string[] = [];
  f.router.afterEach((to, _from, failure) => { if (!failure) routes.push(to.path); });
  await f.router.push(path);
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), f.s);
  m.mount(); await settle();
  const route = () => f.router.currentRoute.value;
  const nodes = () => all(m.container);
  const form = () => nodes().find(n => typeof n.props.onSubmit === 'function');
  const fields = () => nodes().filter(n => typeof n.props['onUpdate:modelValue'] === 'function' && n.props.class !== 'language-select');
  const find = (fn: (n: MemoryNode) => boolean) => {
    const node = nodes().find(fn); assert.ok(node, '未找到控件 ' + String(fn)); return node;
  };
  const action = (key: string) => nodes().find(n => n.props['data-action'] === key);
  const press = (key: string) => click(find(n => n.type === 'button' && textOf(n).trim() === f.s.t(key)));
  const calls = () => f.calls.map(c => c.method!.toUpperCase() + ' ' + c.url);
  const count = (name: string) => calls().filter(k => k === name).length;
  const alerts = () => nodes().filter(n => n.props.role === 'alert').length;
  const same = (value: string) => !!value && value === f.s.user.token && value === storage.getItem(TOKEN_KEY);
  const changed = () => nodes().some(n => n.props.role === 'status' && textOf(n).includes(f.s.t('auth.sessionChanged')));
  const trace = (step: string, extra: Record<string, boolean | number> = {}) => console.log('R32-PAGE', JSON.stringify({
    path, step, route: route().fullPath, routes, calls: calls(), original: same(initial), present: !!storage.getItem(TOKEN_KEY),
    changed: changed(), form: !!form(), fields: fields().length, retry: !!action('retry-callback'), back: !!action('return-session'),
    alerts: alerts(), status: nodes().some(n => n.props.role === 'status'), warnings: f.warnings.length, errors: f.errors.length,
    ready: f.s.user.ready, locked: f.s.user.needChangePwd, keys: storage.keys, saved: storage.saved, removed: storage.removed, ...extra,
  }));
  return { ...f, ...m, changed, storage, initial, routes, route, nodes, form, fields, action, press, count, alerts, same, trace };
}

type Page = Awaited<ReturnType<typeof page>>;
async function submit(p: Page, user: ReturnType<typeof credential>, keep: boolean) {
  const fields = p.fields(); assert.equal(fields.length, 3);
  [user.username, user.password, keep].forEach((value, i) => update(fields[i], value));
  const send = p.form()!.props.onSubmit as (event: { preventDefault(): void }) => unknown;
  await send({ preventDefault() {} }); await settle();
}
async function checkFill(p: Page, expected?: ReturnType<typeof credential>) {
  const match = () => {
    const fields = p.fields();
    return fields.length === 3 && fields[0].props.modelValue === (expected?.username ?? '') &&
      fields[1].props.modelValue === (expected?.password ?? '') && fields[2].props.modelValue === !!expected;
  };
  for (let i = 0; expected && !match() && i < 30; i++) await new Promise(resolve => setTimeout(resolve, 5));
  const saved = await p.s.remembered.load(); await settle();
  const matches = expected ? saved?.password === expected.password && saved.username === expected.username : !saved;
  p.trace('实际回填', { stored: !!saved, matches, filled: match() });
  assert.equal(matches, true); assert.equal(match(), true);
}


function verifyReplacement(p: Page, current: string) {
  assert.ok(p.same(current) && p.s.user.ready && p.changed());
  assert.equal(!!p.form() || !!p.action('retry-callback') || !!p.action('continue-register') || !!p.action('continue-login'), false);
  assert.equal(p.alerts() + p.errors.length + p.warnings.length + p.fields().length, 0);
  assert.ok(p.action('return-session'));
  assert.equal(p.count(bind) + p.count('POST /auth/bind/register') + p.count('POST /iot/tool/register'), 0);
  assert.equal(p.count(menus), 0);
}

const results: Array<[Callback, string, Handler]> = [
  ['bindId', '有效', ok({ code: 200, msg: 'sample' })],
  ['bindId', '失效', ok({ code: 200, bindAccount: false })],
  ['bindId', '网络失败', network],
  ['bindId', '业务失败', ok({ code: 500, msg: 'Old' })],
  ['errorId', '带消息', ok({ code: 200, msg: 'Old' })],
  ['errorId', '业务失败', ok({ code: 500, msg: 'Old' })],
  ['errorId', '网络失败', network],
  ['loginId', '成功', () => ({ body: signed() })],
];
for (const path of entries) {
  for (const [key, result, reply] of results) {
    test('R32 REG-13 换号后晚到 ' + path + ' ' + key + result, async () => {
      const late = deferred<void>(), action = callbacks[key], url = address(path, key);
      const p = await page(url, { [action]: async config => { await late.promise; return reply(config); } });
      try {
        assert.equal(p.count(action), 1);
        await p.s.login(credential()); await settle();
        const current = p.s.user.token;
        p.trace('换号等待' + result);
        late.resolve(); await settle(); p.trace('晚到' + result, { matched: p.same(current) });
        assert.equal(p.route().fullPath, url); verifyReplacement(p, current);
        await click(p.action('return-session')!); p.trace('换号主动返回');
        assert.equal(p.route().fullPath, '/index'); assert.ok(p.same(current));
        assert.equal(p.count(action), 1); assert.equal(p.count(read), 2);
        assert.equal(p.count(captcha), 0); assert.equal(p.count(menus), 1);
      } finally { late.resolve(); p.unmount(); }
    });
  }
  for (const key of ['bindId', 'errorId', 'loginId'] as const) {
    test('R32 REG-13 已失败再换号，旧重试无效 ' + path + ' ' + key, async () => {
      const action = callbacks[key], p = await page(address(path, key), { [action]: network });
      try {
        const retry = p.action('retry-callback'); assert.ok(retry);
        await p.s.login(credential()); await settle();
        const current = p.s.user.token;
        await click(retry); p.trace('旧按钮');
        verifyReplacement(p, current); assert.equal(p.count(action), 1); assert.equal(p.count(captcha), 0);
        await click(p.action('return-session')!); assert.equal(p.route().fullPath, '/index');
      } finally { p.unmount(); }
    });

    test('R32 REG-13 原账号主动返回保留安全目标 ' + path + ' ' + key, async () => {
      const p = await page(address(path, key), { [social]: network });
      try {
        assert.equal(p.count(callbacks[key]), 1); assert.equal(p.changed(), false);
        assert.equal(!!p.form(), key === 'bindId');
        await click(p.action('return-session')!); p.trace('原账号返回');
        assert.equal(p.route().fullPath, target); assert.ok(p.same(p.initial));
        assert.equal(p.count(captcha), key === 'bindId' ? 1 : 0);
        assert.equal(p.count(read), 1); assert.equal(p.count(menus), 1);
      } finally { p.unmount(); }
    });
  }
}

for (const path of ['/login', '/register']) {
  test('R32 REG-13 已通过预检后换号，旧表单和刷新按钮失效 ' + path, async () => {
    const p = await page(address(path, 'bindId'), { [captcha]: ok({ code: 200, captchaEnabled: true }) });
    try {
      const refresh = p.nodes().find(n => n.props.class === 'captcha-button'), send = p.form()?.props.onSubmit;
      assert.ok(refresh && typeof send === 'function');
      await p.s.login(credential()); await settle();
      await click(refresh); await send({ preventDefault() {} }); await settle(); p.trace('旧表单');
      verifyReplacement(p, p.s.user.token); assert.equal(p.count(captcha), 1); assert.equal(p.count(link), 1);
    } finally { p.unmount(); }
  });
}

for (const action of [login, bind, social]) {
  test('R32 REG-13 本次登录正常取得令牌保留业务目标 ' + action, async () => {
    const late = deferred<Reply>(), started = deferred<void>();
    const path = action === social ? address('/register', 'loginId') : action === bind ? address('/login', 'bindId') : '/login?' + redirect;
    const p = await page(path, { [read]: () => { started.resolve(); return late.promise; } }, false);
    try {
      const submitted = action === social ? undefined : submit(p, credential(), true);
      await started.promise; await settle();
      p.trace('本次令牌待确认'); assert.equal(p.changed(), false);
      late.resolve({ body: info() }); await submitted; await settle(); p.trace('登录成功');
      assert.equal(p.route().fullPath, target); assert.equal(p.count(action), 1);
      assert.equal(p.count(read), 1); assert.equal(p.count(menus), 1);
      assert.equal(p.storage.saved, action === social ? 0 : 1);
    } finally { late.resolve({ body: info() }); p.unmount(); }
  });
}

// 两个页面在任一登录提交前已独立打开。只共享隔离存储，记录次数及是否匹配。
for (const first of [login, bind]) {
  for (const second of [login, bind]) {
    for (const recovery of [false, true]) {
      for (const keep of [true, false]) {
        test('R32 REG-14 ' + first + ' → ' + second + (recovery ? ' 恢复迟到' : ' 首读迟到') + (keep ? ' 勾选' : ' 取消'), async () => {
          const storage = new IsolatedStorage(), next = credential();
          const open = (action: string) => page(action === bind ? '/login?bindId=sample' : '/login', {}, false, storage);
          const a = await open(first), b = await open(second);
          const late = deferred<Reply>(), started = deferred<void>();
          try {
            assert.ok(a.pinia !== b.pinia && a.s !== b.s && a.router !== b.router);
            if (recovery) {
              a.handlers.set(read, network); await submit(a, credential(), true);
              assert.equal(a.route().path, '/session-error');
            }
            a.handlers.set(read, () => { started.resolve(); return late.promise; });
            const waiting = recovery ? a.press('app.retry') : submit(a, credential(), true);
            await started.promise;
            const previous = a.s.user.token;
            assert.ok(a.same(previous)); assert.equal(storage.saved, 0);
            b.handlers.set(read, ok({ ...info(), user: { userId: 2, userName: 'second' } }));
            await submit(b, next, keep);
            const current = b.s.user.token;
            assert.ok(b.same(current) && current !== previous && b.s.user.ready);
            assert.equal(b.route().path, '/index');
            const writes = keep ? 1 : 0;
            assert.equal(storage.saved, writes); assert.equal(storage.keys, writes);
            late.resolve({ body: info() }); await waiting; await settle();
            const matched = b.same(current) && b.s.user.ready && b.s.user.user?.userId === 2;
            a.trace('甲页迟到', { recovery, keep }); b.trace('乙页当前账号', { matched, keep });
            assert.ok(matched); assert.equal(a.count(first), 1); assert.equal(a.count(read), recovery ? 2 : 1);
            assert.equal(b.count(second), 1); assert.equal(b.count(read), 1);
            await b.s.logout(); await settle(); await checkFill(b, keep ? next : undefined);
            assert.equal(storage.keys, writes); assert.equal(storage.saved, writes); assert.equal(storage.removed, keep ? 0 : 1);
          } finally { late.resolve({ body: info() }); a.unmount(); b.unmount(); }
        });
      }
    }
  }
}

const invalid: Array<[string, unknown]> = [
  ['只有成功码', { code: 200 }], ['空正文', null], ['非对象', '<html>Unexpected</html>'], ['数组', [info()]],
  ['无成功码', { ...info(), code: undefined }], ['错误码类型', { ...info(), code: '200' }],
  ['缺用户', { ...info(), user: undefined }], ['无账号标识', { ...info(), user: { userName: 'operator' } }],
  ['缺用户名', { ...info(), user: { userId: 1 } }], ['空用户名', { ...info(), user: { userId: 1, userName: ' ' } }],
  ['标识为空', { ...info(), user: { userId: '', userName: 'operator' } }],
  ['标识形状错误', { ...info(), user: { userId: {}, userName: 'operator' } }],
  ['缺角色', { ...info(), roles: undefined }], ['非角色集合', { ...info(), roles: 'admin' }],
  ['角色成员错误', { ...info(), roles: [true] }], ['缺权限', { ...info(), permissions: undefined }],
  ['权限成员错误', { ...info(), permissions: [null] }], ['非权限集合', { ...info(), permissions: {} }],
  ['未给改密结论', { ...info(), needChangePwd: undefined }], ['非布尔值', { ...info(), needChangePwd: 'false' }],
];

function verifyPending(p: Page, reads: number, write?: string) {
  assert.equal(p.route().path, '/session-error'); assert.equal(p.route().query.redirect, target);
  assert.ok(p.same(p.s.user.token)); assert.equal(p.s.user.ready, false); assert.equal(p.s.user.menusReady, false);
  assert.equal(p.s.user.user, null); assert.equal(p.count(read), reads); assert.equal(p.count(menus), 0);
  assert.equal(p.storage.saved + p.storage.keys, 0);
  assert.equal(p.count(login) + p.count(bind) + p.count(social), write ? 1 : 0);
  if (write) assert.equal(p.count(write), 1);
  assert.ok(p.text().includes(p.s.t('error.session')));
}

for (const [title, body] of invalid) {
  test('R32 REG-15 直达改密页保留门禁 ' + title, async () => {
    const storage = new IsolatedStorage(); storage.setItem(PASSWORD_FLAG, 'true');
    const p = await page('/change-password?' + redirect, { [read]: ok(body) }, true, storage);
    try {
      p.trace(title); verifyPending(p, 1); assert.ok(p.same(p.initial));
      assert.ok(p.s.user.needChangePwd); assert.equal(storage.getItem(PASSWORD_FLAG), 'true');
      p.handlers.set(read, ok(info(false, [], []))); await p.press('app.retry');
      assert.equal(p.route().fullPath, target); assert.equal(p.count(read), 2); assert.equal(p.count(menus), 1);
      assert.equal(storage.getItem(PASSWORD_FLAG), 'false'); assert.ok(p.s.user.ready);
      assert.equal(p.s.user.permissions.length + p.s.user.roles.length, 0);
    } finally { p.unmount(); }
  });
}

for (const language of ['zh-CN', 'en-US']) {
  for (const key of ['bindId', 'errorId', 'loginId'] as const) {
    test('R32 REG-15 回跳前身份不完整 ' + language + ' ' + key, async () => {
      const storage = new IsolatedStorage(); storage.setItem('language', language);
      const p = await page(address('/register', key), { [read]: ok({ code: 200 }) }, true, storage);
      try {
        p.trace('待续接' + language); verifyPending(p, 1); assert.ok(p.action('cancel-callback'));
        p.handlers.set(read, ok({ ...info(), needChangePwd: undefined })); await p.press('app.retry');
        p.trace('仍缺改密结论' + language); verifyPending(p, 2);
        assert.equal(p.count(callbacks[key]) + p.count(captcha), 0);
        assert.equal(p.errors.length, 1); assert.equal(p.errors[0], p.s.t('error.session'));
        p.handlers.set(read, ok(info(false, [], []))); await p.press('app.retry'); p.trace('恢复续接' + language);
        assert.equal(p.count(callbacks[key]), 1); assert.equal(p.count(captcha), key === 'bindId' ? 1 : 0);
        assert.equal(p.count(menus), key === 'loginId' ? 1 : 0); assert.equal(p.count(read), key === 'loginId' ? 4 : 3);
        assert.equal(p.route().path, key === 'loginId' ? '/user/profile' : '/register');
      } finally { p.unmount(); }
    });
  }

  for (const action of [login, bind, social]) {
    test('R32 REG-15 已获令牌，恢复只读身份 ' + language + ' ' + action, async () => {
      const storage = new IsolatedStorage(); storage.setItem('language', language);
      const current = credential(), path = action === social ? address('/register', 'loginId') :
        action === bind ? address('/login', 'bindId') : '/login?' + redirect;
      const p = await page(path, { [read]: ok({ ...info(), user: null }) }, false, storage);
      try {
        if (action !== social) await submit(p, current, true);
        p.trace('首次身份缺失' + language); verifyPending(p, 1, action);
        assert.equal(!!p.action('cancel-callback'), false); assert.equal(p.errors.length, 0);
        p.handlers.set(read, ok('unexpected')); await p.press('app.retry'); p.trace('恢复正文异常' + language);
        verifyPending(p, 2, action); assert.equal(p.errors.length, 1); assert.equal(p.errors[0], p.s.t('error.session'));
        p.handlers.set(read, ok({ ...info(false, [], []), user: { userName: 'operator', userId: '1' } }));
        await p.press('app.retry'); p.trace('身份完整' + language);
        assert.equal(p.route().fullPath, target); assert.equal(p.count(read), 3); assert.equal(p.count(menus), 1);
        assert.equal(p.count(action), 1); assert.equal(p.count(link), action === bind ? 1 : 0);
        assert.equal(storage.saved, action === social ? 0 : 1); assert.equal(storage.keys, storage.saved);
        await p.s.logout(); await settle(); await checkFill(p, action === social ? undefined : current);
      } finally { p.unmount(); }
    });
  }
}

for (const outcome of ['改密', '401', '403', '退出']) {
  test('R32 REG-15 无效回执恢复时分流 ' + outcome, async () => {
    const p = await page(address('/login', 'bindId'), { [read]: ok({ code: 200 }) });
    try {
      verifyPending(p, 1);
      if (outcome === '退出') await p.press('app.logout');
      else {
        p.handlers.set(read, ok(outcome === '改密' ? info(true) : { code: Number(outcome), needChangePwd: true }));
        await p.press('app.retry');
      }
      p.trace('恢复分流' + outcome);
      const locked = outcome === '改密' || outcome === '403';
      assert.equal(p.route().path, locked ? '/change-password' : '/login');
      assert.equal(p.count(read), outcome === '退出' ? 1 : 2); assert.equal(p.count(menus) + p.count(link), 0);
      assert.equal(!!p.s.user.token, locked); assert.equal(p.s.user.needChangePwd, locked);
      assert.equal(p.warnings.length, outcome === '401' ? 1 : 0);
    } finally { p.unmount(); }
  });
}
