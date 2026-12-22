import assert from 'node:assert/strict';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { MemoryStorage, PASSWORD_FLAG, TOKEN_KEY } from '../src/utils/storage';
import { RememberedLogin } from '../src/utils/remember';
import { harness, info, type Handler, type Reply } from './harness';
import { mountMemory, textOf, type MemoryNode } from './memory-renderer';
import { all, click, component, deferred, settle, update } from './r13-fixture';

const read = 'GET /getInfo', menus = 'GET /getRouters', captcha = 'GET /captchaImage';
const link = 'GET /auth/checkBindId/sample', social = 'GET /auth/login/sample', message = 'GET /auth/getErrorMsg/sample';
const login = 'POST /login', bind = 'POST /auth/bind/login';
const target = '/user/profile?tab=test#account', redirect = 'redirect=' + encodeURIComponent(target);
const callback = '/register?loginId=sample', change = '/change-password?' + redirect;
const ok = (body: unknown): Handler => () => ({ body });
const network: Handler = () => { throw Error('offline'); };
const credential = () => ({ username: crypto.randomUUID().slice(0, 8), password: crypto.randomUUID() });
const signed = () => ({ code: 200, token: crypto.randomUUID() });

class IsolatedStorage extends MemoryStorage {
  saved = 0;
  removed = 0;
  override setItem(key: string, value: string) {
    if (key === 'fastbee.rememberedLogin') this.saved++;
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
    [message]: ok({ code: 500, msg: 'Cancelled' }), [social]: ok(signed()), [bind]: ok(signed()), [login]: ok(signed()),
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
  const trace = (step: string, extra: Record<string, boolean | number> = {}) => console.log('R31-PAGE', JSON.stringify({
    path, step, route: route().fullPath, routes, calls: calls(), original: same(initial), present: !!storage.getItem(TOKEN_KEY),
    form: !!form(), fields: fields().length, retry: !!action('retry-callback'), back: !!action('return-session'),
    alerts: alerts(), status: nodes().some(n => n.props.role === 'status'), warnings: f.warnings.length, errors: f.errors.length,
    ready: f.s.user.ready, locked: f.s.user.needChangePwd, saved: storage.saved, removed: storage.removed, ...extra,
  }));
  return { ...f, ...m, storage, initial, routes, route, nodes, form, fields, action, press, count, alerts, same, trace };
}

for (const stage of ['登录晚到', '首读晚到']) {
  for (const result of ['成功','网络失败','业务失败','失效']) {
    test('R31 换会话 ' + stage + result, async () => {
      const late = deferred<Reply>();
      const p = await page(callback, { [stage === '登录晚到' ? social : read]: async () => {
        const reply = await late.promise;
        if (result === '网络失败') throw Error('offline');
        return reply;
      } }, false);
      try {
        p.handlers.set(read, ok(info()));
        await p.s.login(credential());
        const current = p.s.user.token;
        late.resolve({ body: result === '成功' ? (stage === '登录晚到' ? signed() : info(true)) :
          { code: result === '失效' ? 401 : 500, msg: 'Obsolete' } });
        await settle(); p.trace(stage + result, { matched: p.same(current) });
        assert.ok(p.same(current)); assert.equal(p.s.user.needChangePwd, false);
        assert.equal(p.route().fullPath, callback); assert.equal(p.count(menus), 0);
        assert.equal(!!p.form(), false); assert.equal(p.fields().length, 0);
        assert.equal(p.alerts() + p.errors.length + p.warnings.length, 0);
        assert.equal(!!p.action('retry-callback'), false); assert.equal(!!p.action('continue-register'), false);
        assert.ok(p.nodes().some(n => n.props.role === 'status' && textOf(n).includes(p.s.t('auth.sessionChanged'))));
        await click(p.action('return-session')!); p.trace('主动返回');
        assert.equal(p.route().path, '/index'); assert.ok(p.same(current)); assert.equal(p.count(social), 1);
        assert.equal(p.count(captcha) + p.count('POST /iot/tool/register'), 0);
        assert.equal(p.count(read), stage === '登录晚到' ? 1 : 2); assert.equal(p.count(menus), 1);
      } finally { p.unmount(); }
    });
  }
}

for (const path of ['/login','/register','/auth-redirect','/bind']) {
  for (const [key, action] of [['bindId', link], ['errorId', message], ['loginId', social]]) {
    test('R31 身份恢复后继续尚未执行的回跳 ' + path + ' ' + key, async () => {
      const p = await page(path + '?' + key + '=sample&' + redirect, { [read]: network });
      try {
        assert.equal(p.route().path, '/session-error'); assert.equal(p.route().query.redirect, target);
        assert.equal(p.route().fullPath.includes('sample'), false);
        await p.press('app.retry'); p.trace('动作前连续失败');
        assert.equal(p.count(action), 0); assert.equal(p.count(read), 2); assert.equal(p.count(menus), 0);
        p.handlers.set(read, ok(info()));
        await p.press('app.retry'); p.trace('动作前恢复');
        assert.equal(p.count(action), 1); assert.equal(p.route().path, action === social ? '/user/profile' : path);
        assert.equal(p.count(read), action === social ? 4 : 3); assert.equal(p.count(menus), action === social ? 1 : 0);
        assert.equal(p.count(captcha), action === link ? 1 : 0); assert.equal(!!p.form(), action === link);
        assert.equal(p.same(p.initial), action !== social);
        if (action === message) assert.equal(p.alerts(), 1);
        if (action === social) assert.equal(p.route().fullPath, target);
      } finally { p.unmount(); }
    });
  }
}

for (const boundary of ['退出','离开','切换','改密','失效','绑定过期','取消回跳']) {
  test('R31 身份恢复前 ' + boundary, async () => {
    const p = await page('/register?bindId=sample&redirect=//external.invalid', { [read]: network });
    try {
      assert.equal(p.count(link), 0); assert.equal(p.route().query.redirect, '/index');
      p.handlers.set(read, ok(boundary === '失效' ? { code: 401 } : info(boundary === '改密')));
      if (boundary === '退出') await p.press('app.logout');
      else if (boundary === '离开') {
        await p.router.replace('/index'); await p.router.push('/session-error'); await settle();
        await p.press('app.retry');
      } else if (boundary === '取消回跳') {
        const cancel = p.action('cancel-callback'); assert.ok(cancel); await click(cancel);
      }
      else {
        if (boundary === '切换') await p.s.login(credential());
        if (boundary === '绑定过期') p.handlers.set(link, ok({ code: 200, bindAccount: false }));
        await p.press('app.retry');
      }
      p.trace('边界' + boundary);
      assert.equal(p.count(link), boundary === '绑定过期' ? 1 : 0);
      assert.equal(p.count(social) + p.count(bind), 0);
      if (boundary === '退出' || boundary === '失效') {
        assert.equal(p.route().path, '/login'); assert.equal(!!p.s.user.token, false);
      } else if (boundary === '改密') {
        assert.equal(p.route().path, '/change-password'); assert.equal(p.count(menus), 0);
      } else if (boundary === '绑定过期') {
        assert.equal(!!p.form(), false); assert.ok(p.action('return-session')); assert.equal(p.alerts(), 1);
      } else assert.equal(p.route().path, '/index');
    } finally { p.unmount(); }
  });
}

test('R31 尚未登录的回跳恢复后登录成功，后续重试只读用户信息', async () => {
  const p = await page(callback + '&' + redirect, { [read]: network });
  try {
    let n = 0;
    p.handlers.set(read, config => ++n === 1 ? { body: info() } : network(config));
    await p.press('app.retry'); p.trace('回跳已成功但新账号首读失败');
    assert.equal(p.count(social), 1); assert.equal(p.route().path, '/session-error');
    assert.equal(!!p.action('cancel-callback'), false);
    p.handlers.set(read, ok(info()));
    await p.press('app.retry'); p.trace('已完成登录只补读取');
    assert.equal(p.route().fullPath, target); assert.equal(p.count(social), 1); assert.equal(p.count(read), 4);
  } finally { p.unmount(); }
});

for (const request of [login, bind]) {
  test('R31 取消记住后从恢复页直接退出也不回填旧账号 ' + request, async () => {
    const storage = new IsolatedStorage(), previous = credential();
    await new RememberedLogin(storage).save(previous.username, previous.password, true);
    const p = await page(request === login ? '/login' : '/login?bindId=sample', { [read]: network }, false, storage);
    try {
      await checkFill(p, previous);
      await submit(p, credential(), false);
      assert.equal(p.route().path, '/session-error');
      await p.press('app.logout'); await checkFill(p);
      assert.equal(p.storage.removed, 1); assert.equal(p.count(request), 1);
    } finally { p.unmount(); }
  });
}

test('R31 登录被拒绝时保留已有选择', async () => {
  const storage = new IsolatedStorage(), previous = credential();
  await new RememberedLogin(storage).save(previous.username, previous.password, true);
  const p = await page('/login', { [login]: ok({ code: 500, msg: 'Rejected' }) }, false, storage);
  try {
    await checkFill(p, previous); await submit(p, credential(), false);
    const saved = await p.s.remembered.load();
    const matches = saved?.username === previous.username && saved.password === previous.password;
    p.trace('拒绝后保留', { matches });
    assert.equal(matches, true); assert.equal(storage.removed, 0); assert.equal(p.count(read), 0);
  } finally { p.unmount(); }
});

for (const kind of ['正常','失效','临时失败','确需改密','当前403']) {
  test('R31 直接打开改密页，持久标记与服务端分流 ' + kind, async () => {
    const storage = new IsolatedStorage(); storage.setItem(PASSWORD_FLAG, 'true');
    const p = await page(change, { [read]: kind === '临时失败' ? network : ok(kind === '失效' ? { code: 401 } :
      kind === '当前403' ? { code: 403, needChangePwd: true } : info(kind === '确需改密')) }, true, storage);
    try {
      p.trace('旧标记' + kind); assert.equal(p.count(read), 1);
      if (kind === '失效') {
        assert.equal(p.route().path, '/login'); assert.equal(!!p.s.user.token, false); assert.equal(p.warnings.length, 1);
        assert.equal(p.count(menus), 0);
      } else if (kind === '正常' || kind === '临时失败') {
        if (kind === '临时失败') {
          assert.equal(p.route().path, '/session-error'); assert.equal(p.count(menus), 0);
          await p.press('app.retry'); assert.equal(p.errors.length, 2);
          p.handlers.set(read, ok(info())); await p.press('app.retry'); p.trace('改密页恢复');
          assert.equal(p.count(read), 3);
        }
        assert.equal(p.route().fullPath, target); assert.equal(p.count(menus), 1);
        assert.equal(storage.getItem(PASSWORD_FLAG), 'false'); assert.equal(p.routes.includes('/change-password'), false);
      } else {
        assert.equal(p.route().path, '/change-password'); assert.equal(p.s.user.needChangePwd, true);
        assert.equal(p.route().query.redirect, target);
        await Promise.all([p.s.passwordRequired(), p.s.passwordRequired()]);
        assert.equal(p.count(read), 1); assert.equal(p.count(menus), 0);
        assert.equal(p.routes.filter(path => path === '/change-password').length, 1);
        await p.router.push('/index'); await settle();
        assert.equal(p.route().path, '/change-password'); assert.equal(p.count(menus), 0); assert.equal(p.count(read), 1);
        const next = 'A9' + crypto.randomUUID().slice(0, 10);
        await p.s.changePassword(crypto.randomUUID().slice(0, 12), next, next); await settle(); p.trace('改后重登');
        assert.equal(p.route().path, '/login'); assert.equal(!!p.s.user.token, false);
        assert.equal(p.count('POST /logout'), 1); assert.equal(p.count('PUT /system/user/profile/updatePwd'), 1);
      }
    } finally { p.unmount(); }
  });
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
  p.trace('回填', { stored: !!saved, matches, filled: match() });
  assert.equal(matches, true); assert.equal(match(), true);
}

for (const request of [login, bind]) {
  for (const keep of [true, false]) {
    for (const retry of [true, false]) {
      test('R31 登录选择 ' + request + (keep ? ' 勾选' : ' 取消') + (retry ? ' 恢复' : ' 直接'), async () => {
        const storage = new IsolatedStorage(), previous = credential(), current = credential();
        await new RememberedLogin(storage).save(previous.username, previous.password, true);
        const p = await page(request === login ? '/login' : '/login?bindId=sample', retry ? { [read]: network } : {}, false, storage);
        try {
          await checkFill(p, previous);
          await submit(p, current, keep);
          if (retry) {
            assert.equal(p.route().path, '/session-error');
            await p.press('app.retry'); p.trace('选择后重复读取失败');
            p.handlers.set(read, ok(info())); await p.press('app.retry');
          }
          assert.equal(p.route().path, '/index'); assert.equal(p.count(request), 1);
          assert.equal(p.count(read), retry ? 3 : 1);
          await p.s.logout(); await settle(); await checkFill(p, keep ? current : undefined);
          assert.equal(storage.saved, keep ? 2 : 1); assert.equal(storage.removed, keep ? 0 : 1);
        } finally { p.unmount(); }
      });
    }
  }
}

for (const keep of [true, false]) {
  test('R31 恢复等待期间换会话不覆盖新选择 ' + (keep ? '勾选' : '取消'), async () => {
    const p = await page('/login?bindId=sample', { [read]: network }, false);
    try {
      await submit(p, credential(), keep);
      const late = deferred<Reply>(); p.handlers.set(read, () => late.promise);
      const recovery = p.press('app.retry'); await settle();
      const current = credential();
      p.handlers.set(read, ok(info())); await p.s.login(current);
      await p.s.remembered.save(current.username, current.password, true);
      late.resolve({ body: info() }); await recovery;
      await p.s.logout(); await settle(); await checkFill(p, current);
      assert.equal(p.count(bind), 1); assert.equal(p.count(login), 1);
    } finally { p.unmount(); }
  });
}

test('R31 回跳已失败再切换账号也不能重试旧请求', async () => {
  const p = await page(callback, { [social]: network }, false);
  try {
    const retry = p.action('retry-callback'); assert.ok(retry);
    await p.s.login(credential()); await settle();
    await click(retry); p.trace('已失败后切换');
    assert.equal(p.count(social), 1); assert.equal(p.alerts(), 0); assert.equal(!!p.form(), false);
    assert.equal(!!p.action('retry-callback'), false); assert.ok(p.action('return-session'));
  } finally { p.unmount(); }
});

test('R31 回跳恢复前切换账号不带入旧目标和动作', async () => {
  const p = await page(callback + '&' + redirect, { [read]: network });
  try {
    p.handlers.set(read, ok(info())); await p.s.login(credential()); await settle();
    assert.equal(!!p.action('cancel-callback'), false);
    await p.press('app.retry'); p.trace('切换后恢复');
    assert.equal(p.route().fullPath, '/index'); assert.equal(p.count(social), 0);
  } finally { p.unmount(); }
});

test('R31 恢复页外部查询不能伪造回跳', async () => {
  const p = await page('/session-error?loginId=sample&redirect=' + encodeURIComponent(callback));
  try {
    assert.equal(!!p.action('cancel-callback'), false);
    await p.press('app.retry'); p.trace('仅从原导航恢复');
    assert.equal(p.route().fullPath, '/index'); assert.equal(p.count(social), 0);
  } finally { p.unmount(); }
});

for (const event of ['退出','失效']) {
  test('R31 用户信息恢复前' + event + '不提交待确认的记住选择', async () => {
    const p = await page('/login', { [read]: network }, false);
    try {
      await submit(p, credential(), true);
      assert.equal(p.storage.saved, 0);
      if (event === '退出') await p.press('app.logout');
      else { p.handlers.set(read, ok({ code: 401 })); await p.press('app.retry'); }
      await checkFill(p); assert.equal(p.storage.saved, 0);
      p.handlers.set(read, ok(info())); await p.s.login(credential()); await p.s.logout();
      await checkFill(p); assert.equal(p.storage.saved, 0);
    } finally { p.unmount(); }
  });
}

test('R31 已有令牌收到实时改密要求后，晚到的普通身份不能解除门禁', async () => {
  const late = deferred<Reply>();
  const p = await page('/session-error?' + redirect, { [read]: () => late.promise });
  try {
    const recovery = p.press('app.retry'); await settle();
    p.handlers.set('GET /controlled', ok({ code: 403, needChangePwd: true }));
    await Promise.allSettled(Array.from({ length: 3 }, () => p.s.http.request({ url: '/controlled' })));
    await settle(); late.resolve({ body: info() }); await recovery;
    p.trace('并发实时改密');
    assert.equal(p.route().path, '/change-password'); assert.equal(p.s.user.needChangePwd, true);
    assert.equal(p.count(read), 1); assert.equal(p.count(menus), 0);
    assert.equal(p.routes.filter(path => path === '/change-password').length, 1);
  } finally { p.unmount(); }
});
