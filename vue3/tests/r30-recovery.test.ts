import assert from 'node:assert/strict';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { TOKEN_KEY } from '../src/utils/storage';
import { harness, info, type Handler, type Reply } from './harness';
import { mountMemory, textOf, type MemoryNode } from './memory-renderer';
import { all, click, component, deferred, settle, update } from './r13-fixture';

const check = 'GET /auth/checkBindId/fixture-bind', bind = 'POST /auth/bind/login';
const social = 'GET /auth/login/fixture', login = 'POST /login', read = 'GET /getInfo';
const menus = 'GET /getRouters', captcha = 'GET /captchaImage', register = 'POST /auth/bind/register';
const message = 'GET /auth/getErrorMsg/fixture', bound = '/login?bindId=fixture-bind';
const target = '/user/profile?tab=a#pwd', redirect = 'redirect=' + encodeURIComponent(target);
const ok = (body: unknown): Handler => () => ({ body });
const network: Handler = () => { throw Error('controlled'); };
type Locale = 'zh-CN' | 'en-US';

async function page(path: string, lang: Locale, token?: string, handlers: Record<string, Handler> = {}, locked = false) {
  const f = harness({ token, needChangePwd: locked, components: {
    login: await component('views/login.vue'), register: await component('views/register.vue'), error: await component('views/error.vue'),
  } });
  const successes: string[] = [];
  f.s.ui.success = value => successes.push(value);
  for (const [key, fn] of Object.entries({
    [captcha]: ok({ code: 200, captchaEnabled: false }), [check]: ok({ code: 200, msg: 'fixture-bind' }),
    [bind]: ok({ code: 200, token: 'linked' }), [register]: ok({ code: 200, token: 'ignored' }),
    [social]: ok({ code: 200, token: 'social' }), [message]: ok({ code: 500, msg: 'Fixture cancelled' }), ...handlers,
  })) f.handlers.set(key, fn);
  await f.s.setLanguage(lang);
  await f.router.push(path);
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), f.s);
  m.mount(); await settle();
  const nodes = () => all(m.container);
  const find = (fn: (n: MemoryNode) => boolean) => {
    const node = nodes().find(fn); assert.ok(node, '未找到 ' + String(fn)); return node;
  };
  const action = (key: string) => find(n => n.props['data-action'] === key);
  const button = (key: string) => find(n => n.type === 'button' && textOf(n).trim() === f.s.t(key));
  const form = () => nodes().find(n => typeof n.props.onSubmit === 'function');
  async function send(registration = false) {
    const inputs = nodes().filter(n => typeof n.props['onUpdate:modelValue'] === 'function' && n.props.class !== 'language-select');
    const values = registration ? ['sample','10000000000','Demo-12','Demo-12',true] : ['sample','Demo-12'];
    values.forEach((v, i) => update(inputs[i], v));
    const submit = form()!.props.onSubmit as (e: { preventDefault(): void }) => unknown;
    await submit({ preventDefault() {} }); await settle();
  }
  const calls = () => f.calls.map(c => c.method!.toUpperCase() + ' ' + c.url);
  const count = (key: string) => calls().filter(value => value === key).length;
  const route = () => f.router.currentRoute.value;
  const stored = () => f.storage.getItem(TOKEN_KEY);
  const alerts = () => nodes().filter(n => n.props.type === 'error' && n.props.title).map(n => n.props.title);
  const trace = (step: string) => console.log('R30-PAGE', JSON.stringify({
    lang, path, step, route: route().fullPath, calls: calls(), ready: f.s.user.ready, locked: f.s.user.needChangePwd,
    identity: !stored() ? 'none' : token === stored() ? 'original' : 'new', form: !!form(), alerts: alerts(),
    buttons: nodes().filter(n => n.type === 'button').map(textOf), errors: f.errors, warnings: f.warnings, successes,
  }));
  return { ...f, ...m, nodes, find, form, button, action, send, count, stored, route, alerts, trace, successes };
}

const entries = [
  [social, '/register?loginId=fixture&', 'social'],
  [login, '/login?', 'session-a'],
  [bind, bound + '&', 'linked'],
] as const;
for (const lang of ['zh-CN','en-US'] as const) {
  for (const token of ['original', undefined]) {
    test('R30 绑定登录链接进入注册并返回 ' + (token ? '已有会话 ' : '匿名 ') + lang, async () => {
      const p = await page(bound, lang, token);
      try {
        const link = p.find(n => n.type === 'a' && textOf(n) === p.s.t('auth.register'));
        await p.router.push(String(link.props.href)); await settle(); p.trace('进入注册');
        assert.equal(p.route().fullPath, '/register?bindId=fixture-bind');
        assert.equal(p.count(check), 2); assert.equal(p.count(read), token ? 1 : 0);
        assert.equal(p.stored(), token ?? null);
        await p.send(true); p.trace('注册成功');
        assert.equal(p.count(register), 1); assert.equal(p.count(login) + p.count(bind), 0);
        assert.equal(p.stored(), token ?? null); assert.equal(p.route().path, token ? '/index' : '/login');
        assert.deepEqual(p.successes, [p.s.t(token ? 'auth.registeredKeepSession' : 'auth.registered')]);
      } finally { p.unmount(); }
    });
  }

  for (const [write, path, expected] of entries) {
    test('R30 取得令牌后只重试读取 ' + write + ' ' + lang, async () => {
      const p = await page(path + redirect, lang, undefined, { [read]: network });
      try {
        if (write !== social) await p.send();
        p.trace('首次读取失败');
        assert.equal(p.route().path, '/session-error'); assert.equal(p.route().query.redirect, target);
        assert.equal(p.stored(), expected); assert.equal(p.s.user.ready, false); assert.equal(!!p.form(), false);
        assert.equal(p.count(read), 1); assert.equal(p.count(menus), 0);
        assert.deepEqual(p.errors, []); assert.deepEqual(p.warnings, []);
        await click(p.button('app.retry')); p.trace('再次读取失败');
        assert.equal(p.count(read), 2); assert.equal(p.errors.length, 1);
        assert.equal(p.stored(), expected); assert.equal(p.route().path, '/session-error');
        p.handlers.set(read, ok(info()));
        await click(p.button('app.retry')); p.trace('恢复成功');
        assert.equal(p.route().fullPath, target); assert.equal(p.stored(), expected);
        assert.equal(p.count(read), 3); assert.equal(p.count(menus), 1); assert.equal(p.count(write), 1);
        assert.equal(p.count(captcha), write === social ? 0 : 1); assert.equal(p.count(check), write === bind ? 1 : 0);
        assert.equal(p.errors.length, 1); assert.equal(p.warnings.length, 0);
      } finally { p.unmount(); }
    });
  }

  test('R30 提交时绑定过期只允许主动普通登录 ' + lang, async () => {
    const p = await page(bound + '&' + redirect, lang, undefined, { [bind]: ok({ code: 409, msg: 'expired' }) });
    try {
      await p.send(); p.trace('提交时过期');
      assert.deepEqual(p.alerts(), [p.s.t('auth.loginLinkExpired')]); assert.equal(!!p.form(), false);
      assert.equal(p.route().fullPath.includes('fixture-bind'), false);
      assert.equal(p.count(captcha), 1); assert.equal(p.count(bind), 1); assert.equal(p.count(login), 0);
      assert.equal(p.stored(), null); assert.deepEqual(p.errors, []);
      assert.equal(p.nodes().some(n => n.props['data-action'] === 'retry-callback'), false);
      await click(p.action('continue-login')); p.trace('继续普通登录');
      assert.equal(p.route().query.bindId, undefined); assert.equal(p.count(captcha), 2);
      await p.send(); p.trace('普通登录成功');
      assert.equal(p.route().fullPath, target); assert.equal(p.count(bind), 1); assert.equal(p.count(login), 1);
      assert.equal(p.count(check), 1); assert.equal(p.stored(), 'session-a');
      assert.equal('bindId' in JSON.parse(String(p.calls.find(c => c.url === '/login')!.data)), false);
    } finally { p.unmount(); }
  });
}

for (const [query, request] of [['bindId=fixture-bind', check], ['loginId=fixture', social], ['errorId=fixture', message]]) {
  test('R30 已有会话直接访问注册回跳 ' + query, async () => {
    const p = await page('/register?' + query + '&redirect=//invalid.example', 'zh-CN', 'original');
    try {
      p.trace('已有会话直接进入');
      assert.equal(p.count(request), 1); assert.equal(p.stored(), request === social ? 'social' : 'original');
      assert.equal(p.count(read), request === social ? 2 : 1);
      if (request !== social) {
        assert.equal(p.route().path, '/register'); assert.equal(!!p.form(), request === check);
        if (request === message) assert.deepEqual(p.alerts(), ['Fixture cancelled']);
        await click(p.action('return-session')); p.trace('明确返回当前账号');
      }
      assert.equal(p.route().fullPath, '/index'); assert.equal(p.count('POST /logout'), 0);
    } finally { p.unmount(); }
  });
}

for (const path of [bound, '/register?bindId=fixture-bind','/auth-redirect?loginId=fixture','/bind?errorId=fixture']) {
  test('R30 强制改密优先 ' + path, async () => {
    const p = await page(path + '&' + redirect, 'zh-CN', 'original', {}, true);
    try {
      p.trace('已有会话改密'); assert.equal(p.route().path, '/change-password'); assert.equal(p.route().query.redirect, target);
      assert.equal(p.count(check) + p.count(social) + p.count(message) + p.count(captcha) + p.count(menus), 0);
      assert.equal(p.stored(), 'original');
    } finally { p.unmount(); }
  });
}

test('R30 已有会话普通公共页和外部重定向仍受保护', async () => {
  const p = await page('/login?' + redirect, 'zh-CN', 'original');
  try {
    assert.equal(p.route().fullPath, target);
    await p.router.push('/register?redirect=//invalid.example'); await settle(); p.trace('普通注册');
    assert.equal(p.route().fullPath, '/index'); assert.equal(p.count(captcha), 0);
  } finally { p.unmount(); }
});

test('R30 已有失效会话不执行回跳', async () => {
  const p = await page(bound + '&' + redirect, 'en-US', 'old', { [read]: ok({ code: 401 }) });
  try {
    p.trace('旧会话已失效');
    assert.equal(p.count(check), 0); assert.equal(p.stored(), null); assert.equal(p.route().path, '/login');
    assert.equal(p.route().query.redirect, target); assert.deepEqual(p.warnings, [p.s.t('request.unauthorized')]);
  } finally { p.unmount(); }
});

test('R30 有效绑定的账号错误可改正后重试', async () => {
  const p = await page(bound, 'en-US', undefined, { [bind]: ok({ code: 450, msg: 'Check account' }) });
  try {
    await p.send(); p.trace('账号错误'); assert.deepEqual(p.alerts(), ['Check account']); assert.ok(p.form());
    p.handlers.set(bind, ok({ code: 200, token: 'linked' })); await p.send();
    assert.equal(p.count(captcha), 2); assert.equal(p.count(check), 1); assert.equal(p.count(bind), 2);
    assert.equal(p.count(login), 0); assert.equal(p.stored(), 'linked');
  } finally { p.unmount(); }
});

for (const [write, path] of entries) {
  test('R30 恢复后强制改密 ' + write, async () => {
    const p = await page(path + redirect, 'en-US', undefined, { [read]: network });
    try {
      if (write !== social) await p.send();
      p.handlers.set(read, ok(info(true))); await click(p.button('app.retry')); p.trace('恢复后要求改密');
      assert.equal(p.route().path, '/change-password'); assert.equal(p.route().query.redirect, target);
      assert.equal(p.count(write), 1); assert.equal(p.count(read), 2); assert.equal(p.count(menus), 0);
    } finally { p.unmount(); }
  });
  test('R30 首次读取会话已失效 ' + write, async () => {
    const p = await page(path + redirect, 'en-US', undefined, { [read]: ok({ code: 401 }) });
    try {
      if (write !== social) await p.send();
      p.trace('新会话失效'); assert.equal(p.stored(), null); assert.equal(p.route().path, '/login');
      assert.equal(p.route().query.redirect, target); assert.equal(p.count(write), 1); assert.equal(p.count(read), 1);
      assert.deepEqual(p.warnings, [p.s.t('request.unauthorized')]); assert.deepEqual(p.errors, []); assert.deepEqual(p.alerts(), []);
      assert.equal(p.count(captcha), write === bind ? 2 : 1);
    } finally { p.unmount(); }
  });
}

for (const change of ['退出', '换会话']) {
  test('R30 ' + change + '后恢复请求晚到', async () => {
    const p = await page('/register?loginId=fixture&' + redirect, 'zh-CN', undefined, { [read]: network });
    try {
      const late = deferred<Reply>();
      p.handlers.set(read, () => late.promise);
      const retry = p.button('app.retry');
      const attempt = click(retry); await settle();
      const duplicate = click(retry); await settle();
      if (change === '退出') await click(p.button('app.logout'));
      else {
        p.handlers.set(read, ok(info()));
        await p.s.login({ username: 'sample', password: 'Demo-12' });
        await p.router.replace('/index');
      }
      late.resolve({ body: info(true) }); await Promise.all([attempt, duplicate]); p.trace('晚到' + change);
      assert.equal(p.route().path, change === '退出' ? '/login' : '/index');
      assert.equal(p.stored(), change === '退出' ? null : 'session-a'); assert.equal(p.s.user.needChangePwd, false);
      assert.equal(p.count(read), change === '退出' ? 2 : 3); assert.equal(p.count(social), 1);
      assert.deepEqual(p.warnings, []); assert.deepEqual(p.errors, []);
    } finally { p.unmount(); }
  });
}

test('R30 菜单读取失败后只补菜单，回跳本身不得成为恢复目标', async () => {
  const p = await page('/register?loginId=fixture&redirect=' + encodeURIComponent('/bind?loginId=fixture'), 'en-US',
    undefined, { [read]: network, [menus]: network });
  try {
    assert.equal(p.route().query.redirect, '/index');
    p.handlers.set(read, ok(info()));
    await click(p.button('app.retry')); p.trace('仅菜单失败');
    assert.equal(p.route().path, '/session-error'); assert.equal(p.s.user.ready, true);
    assert.equal(p.count(read), 2); assert.equal(p.count(menus), 1); assert.equal(p.errors.length, 1);
    p.handlers.set(menus, ok({ code: 200, data: [] }));
    await click(p.button('app.retry')); p.trace('只补菜单');
    assert.equal(p.route().path, '/index'); assert.equal(p.count(read), 2); assert.equal(p.count(menus), 2);
    assert.equal(p.count(social), 1); assert.equal(p.errors.length, 1);
  } finally { p.unmount(); }
});

for (const code of [401,403]) {
  test('R30 恢复时服务端会话限制 ' + code, async () => {
    const p = await page(bound + '&' + redirect, 'zh-CN', undefined, { [read]: network });
    try {
      await p.send();
      p.handlers.set(read, ok({ code, needChangePwd: code === 403 }));
      await click(p.button('app.retry')); p.trace('恢复限制' + code);
      assert.equal(p.route().path, code === 401 ? '/login' : '/change-password');
      assert.equal(p.route().query.redirect, target);
      assert.equal(p.stored(), code === 401 ? null : 'linked');
      assert.equal(p.count(read), 2); assert.equal(p.count(menus), 0);
      assert.equal(p.count(bind), 1); assert.equal(p.count(check), 1);
      assert.equal(p.warnings.length, code === 401 ? 1 : 0); assert.deepEqual(p.errors, []);
    } finally { p.unmount(); }
  });
}

test('R30 已有会话在社交登录未返回令牌时可以明确返回，保留安全目标', async () => {
  const p = await page('/register?loginId=fixture&' + redirect, 'en-US', 'original', { [social]: network });
  try {
    p.trace('原账号仍有效'); assert.equal(p.stored(), 'original'); assert.equal(p.count(read), 1);
    assert.equal(p.nodes().some(n => n.props['data-action'] === 'continue-register'), false);
    await click(p.action('return-session'));
    assert.equal(p.route().fullPath, target); assert.equal(p.stored(), 'original');
    assert.equal(p.count(social), 1); assert.equal(p.count('POST /logout'), 0);
  } finally { p.unmount(); }
});

test('R30 用户信息等待中可换会话，旧响应不会改密、提示或跳走', async () => {
  const late = deferred<Reply>();
  const p = await page('/register?loginId=fixture', 'zh-CN', undefined, { [read]: () => late.promise });
  try {
    p.trace('等待读取'); assert.equal(p.stored(), 'social'); assert.equal(p.s.user.ready, false);
    assert.equal(!!p.form(), false); assert.equal(p.count(read), 1);
    p.handlers.set(read, ok(info()));
    await p.s.login({ username: 'sample', password: 'Demo-12' });
    late.resolve({ body: { code: 401 } }); await settle(); p.trace('首读晚到');
    assert.equal(p.route().fullPath, '/register?loginId=fixture'); assert.equal(p.stored(), 'session-a');
    assert.equal(p.s.user.ready, true); assert.equal(p.s.user.needChangePwd, false);
    assert.deepEqual(p.warnings, []); assert.deepEqual(p.errors, []); assert.deepEqual(p.alerts(), []);
  } finally { p.unmount(); }
});

test('R30 等待社交登录时换会话，原回跳晚到不能替换新令牌', async () => {
  const late = deferred<Reply>();
  const p = await page('/register?loginId=fixture', 'zh-CN', undefined, { [social]: () => late.promise });
  try {
    await p.s.login({ username: 'sample', password: 'Demo-12' });
    late.resolve({ body: { code: 200, token: 'obsolete' } }); await settle(); p.trace('登录晚到');
    assert.equal(p.stored(), 'session-a'); assert.equal(p.count(read), 1); assert.equal(p.count(menus), 0);
    assert.equal(p.route().path, '/register'); assert.deepEqual(p.alerts(), []);
  } finally { p.unmount(); }
});

test('R30 已有会话绑定预检失败可主动退出，禁止隐式切换', async () => {
  const p = await page(bound, 'en-US', 'original', { [check]: ok({ code: 200, bindAccount: false }) });
  try {
    p.trace('已有会话预检失效');
    assert.equal(p.stored(), 'original'); assert.equal(p.count('POST /logout'), 0);
    assert.equal(!!p.form(), false); assert.equal(p.nodes().some(n => n.props['data-action'] === 'continue-login'), false);
    await click(p.button('app.logout')); p.trace('主动退出');
    assert.equal(p.stored(), null); assert.equal(p.count('POST /logout'), 1); assert.equal(p.count(check), 1);
    assert.equal(p.route().fullPath, '/login'); assert.ok(p.form());
  } finally { p.unmount(); }
});
