import assert from 'node:assert/strict';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { harness, type Handler, type Reply } from './harness';
import { mountMemory, textOf, type MemoryNode } from './memory-renderer';
import { all, click, component, deferred, settle, update } from './r13-fixture';

// checkBindId 成功时 Java 选择 success(String)，只有失效回执包含 bindAccount=false。
const valid = { code: 200, msg: 'fixture-bind' };
const invalid = { code: 200, msg: '操作成功', bindAccount: false };
const check = 'GET /auth/checkBindId/fixture-bind';
const bind = 'POST /auth/bind/register';
const regular = 'POST /iot/tool/register';
const captcha = 'GET /captchaImage';
const error = 'GET /auth/getErrorMsg/fixture';
const social = 'GET /auth/login/fixture';
const bound = '/register?bindId=fixture-bind';
const ok = (body: unknown): Handler => () => ({ body });
const network: Handler = () => { throw Error('controlled network'); };
type Locale = 'zh-CN' | 'en-US';
async function page(path: string, lang: Locale = 'zh-CN', handlers: Record<string, Handler> = {}, needChangePwd = false) {
  const f = harness({ components: { login: await component('views/login.vue'), register: await component('views/register.vue') }, needChangePwd });
  const successes: string[] = [];
  f.s.ui.success = text => successes.push(text);
  for (const [key, fn] of Object.entries({
    [captcha]: ok({ code: 200, captchaEnabled: false }), [check]: ok(valid),
    [regular]: ok({ code: 200 }), [bind]: ok({ code: 200, token: 'ignored-fixture' }),
    [social]: ok({ code: 200, token: 'fixture-login' }), ...handlers,
  })) f.handlers.set(key, fn);
  await f.s.setLanguage(lang);
  await f.router.push(path);
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), f.s);
  m.mount(); await settle();
  const nodes = () => all(m.container);
  const find = (fn: (n: MemoryNode) => boolean) => {
    const node = nodes().find(fn);
    assert.ok(node, '找不到页面控件 ' + String(fn)); return node;
  };
  const form = () => nodes().find(n => typeof n.props.onSubmit === 'function');
  const send = async () => {
    const submit = form()?.props.onSubmit as ((e: { preventDefault(): void }) => unknown) | undefined;
    await submit?.({ preventDefault() {} }); await settle();
  };
  const fields = () => nodes().filter(n => typeof n.props['onUpdate:modelValue'] === 'function' && n.props.class !== 'language-select');
  const fill = (agreed = true) => {
    const inputs = fields();
    const values = ['sample', '10000000000', 'Demo-12', 'Demo-12'];
    if (inputs.length === 6) values.push('demo');
    assert.equal(inputs.length, values.length + 1);
    values.forEach((v, i) => update(inputs[i], v));
    update(inputs.at(-1)!, agreed);
  };
  const urls = () => f.calls.map(c => c.method!.toUpperCase() + ' ' + c.url);
  const count = (key: string) => urls().filter(x => x === key).length;
  const alerts = () => nodes().filter(n => n.props.type === 'error' && n.props.title).map(n => n.props.title);
  const links = () => nodes().filter(n => n.type === 'a').map(n => n.props.href);
  const choose = async (value: Locale) => {
    const select = find(n => n.props.class === 'language-select');
    await (select.props.onChange as (v: string) => Promise<void>)(value); await settle();
  };
  const route = () => f.router.currentRoute.value.fullPath;
  const trace = (step: string) => console.log('R29-PAGE', JSON.stringify({
    path, lang, step, route: route(), calls: urls(), form: !!form(), alerts: alerts(), notifications: f.errors, successes,
    header: nodes().filter(n => n.type === 'h1').map(textOf).join('').trim(), links: links(),
    submitting: nodes().some(n => n.props.class === 'auth-submit' && n.props.loading === true),
    writes: f.calls.filter(c => c.method === 'post').map(c => ({ url: c.url, fields: Object.keys(JSON.parse(String(c.data))) })),
  }));
  return { ...f, ...m, successes, nodes, find, form, send, fill, fields, urls, count, alerts, links, choose, route, trace };
}
type Page = Awaited<ReturnType<typeof page>>;
const action = (p: Page, id: string) => click(p.find(n => n.props['data-action'] === id));
const expired = {
  'zh-CN': '绑定请求已失效，请重新发起绑定或继续普通注册。',
  'en-US': 'The link has expired. Start linking again or create a regular account.',
};

for (const lang of ['zh-CN', 'en-US'] as const) {
  test('R29 普通注册保留表单、隐私、验证码刷新和站点入口 ' + lang, async () => {
    let version = 0;
    const p = await page('/register', lang, {
      [captcha]: () => ({ body: { code: 200, captchaEnabled: true, uuid: 'v' + ++version } }),
      [regular]: ok({ code: 500, msg: 'Fixture rejected' }),
    });
    try {
      p.trace('普通入口');
      await p.send();
      assert.deepEqual(p.alerts(), [p.s.t('validation.required')]);
      p.fill(false); await p.send();
      assert.deepEqual(p.alerts(), [p.s.t('auth.privacyRequired')]);
      assert.equal(p.count(regular), 0);
      p.fill(); await p.send(); p.trace('普通失败');
      assert.equal(version, 2);
      assert.deepEqual(p.alerts(), ['Fixture rejected']);
      assert.deepEqual(p.errors, []);
      assert.equal(p.fields()[4].props.modelValue, '');
      p.handlers.set(regular, ok({ code: 200 }));
      p.fill(); await p.send(); p.trace('普通成功');
      assert.equal(p.route(), '/login');
      assert.deepEqual(p.successes, [p.s.t('auth.registered')]);
      assert.equal(p.count(regular), 2);
      assert.equal(p.count(bind), 0);
      assert.equal(p.count(check), 0);
    } finally { p.unmount(); }
  });

  test('R29 直接进入绑定注册，预检等待、切语和重复提交 ' + lang, async () => {
    const first = deferred<Reply>(), save = deferred<Reply>();
    const p = await page(bound, lang, { [check]: () => first.promise, [bind]: () => save.promise });
    try {
      p.trace('预检等待');
      assert.equal(!!p.form(), false, '等待预检时不能显示可操作表单');
      assert.ok(p.text().includes(p.s.t('auth.checkingLink')));
      await p.choose(lang === 'zh-CN' ? 'en-US' : 'zh-CN');
      assert.ok(p.text().includes(p.s.t('auth.checkingLink')));
      await p.choose(lang);
      assert.deepEqual(p.urls(), [check]);
      first.resolve({ body: valid }); await settle();
      p.trace('有效绑定');
      assert.ok(p.text().includes(p.s.t('auth.linkRegister')));
      p.fill();
      const one = p.send(), two = p.send(); await settle(); p.trace('绑定提交中');
      assert.equal(p.count(bind), 1);
      assert.equal(p.count(regular), 0);
      assert.equal(p.count(captcha), 1);
      assert.equal(JSON.parse(String(p.calls.find(c => c.url === '/auth/bind/register')!.data)).bindId, 'fixture-bind');
      save.resolve({ body: { code: 200, token: 'ignored-fixture' } });
      await Promise.all([one, two]); p.trace('绑定成功');
      assert.equal(p.route(), '/login');
      assert.equal(!!p.s.user.token, false);
      assert.deepEqual(p.successes, [p.s.t('auth.registered')]);
      assert.equal(p.urls().some(url => url.includes('/preferences/')), false);
    } finally { p.unmount(); }
  });

  for (const kind of ['invalid', 'network', 'expired'] as const) {
    test('R29 绑定失败后须显式恢复普通注册 ' + lang + ' ' + kind, async () => {
      const p = await page(bound, lang, {
        [check]: kind === 'invalid' ? ok(invalid) : kind === 'network' ? network : ok(valid),
        [bind]: ok({ code: 409, msg: expired[lang] }),
      });
      try {
        if (kind === 'expired') { p.fill(); await p.send(); }
        p.trace(kind);
        assert.deepEqual(p.alerts(), [kind === 'network' ? p.s.t('auth.checkFailed') : expired[lang]]);
        assert.deepEqual(p.errors, []);
        assert.equal(!!p.form(), false, '不能把失败的绑定直接转换为提交');
        assert.equal(p.count(bind), kind === 'expired' ? 1 : 0);
        assert.equal(p.count(regular), 0);
        await action(p, 'continue-register');
        assert.equal(p.route(), '/register');
        assert.equal(p.count(regular), 0);
        p.fill(); await p.send(); p.trace(kind + '恢复');
        const write = p.calls.find(c => c.url === '/iot/tool/register');
        assert.ok(write);
        assert.equal('bindId' in JSON.parse(String(write.data)), false);
        assert.equal(p.route(), '/login');
      } finally { p.unmount(); }
    });
  }

  for (const kind of ['message', 'empty', 'network'] as const) {
    test('R29 错误回跳仅一处提示 ' + lang + ' ' + kind, async () => {
      const p = await page('/register?errorId=fixture', lang, {
        [error]: kind === 'network' ? network : ok(kind === 'message' ? { code: 500, msg: 'Fixture cancelled' } : { code: 502, msg: '' }),
      });
      try {
        p.trace('错误回跳' + kind);
        assert.deepEqual(p.urls(), [error]);
        assert.deepEqual(p.errors, []);
        assert.deepEqual(p.alerts(), [kind === 'message' ? 'Fixture cancelled' : p.s.t(kind === 'network' ? 'request.network' : 'auth.loginFailed')]);
        await p.choose(lang === 'en-US' ? 'zh-CN' : 'en-US');
        assert.deepEqual(p.alerts(), [kind === 'message' ? 'Fixture cancelled' : p.s.t(kind === 'network' ? 'request.network' : 'auth.loginFailed')]);
        assert.deepEqual(p.urls(), [error]);
        await action(p, 'continue-register');
        assert.equal(p.route(), '/register');
        assert.ok(p.form());
        assert.deepEqual(p.alerts(), []);
      } finally { p.unmount(); }
    });
  }

  for (const locked of [false, true]) {
    test('R29 登录回跳优先，不并行注册或预检 ' + lang + ' ' + locked, async () => {
      const wait = deferred<Reply>();
      const path = '/register?loginId=fixture&bindId=fixture-bind&errorId=fixture&redirect=/user/profile';
      const p = await page(path, lang, { [social]: () => wait.promise }, locked);
      try {
        p.trace('登录回跳等待');
        assert.deepEqual(p.urls(), [social]);
        assert.equal(!!p.form(), false, '登录回跳不允许注册');
        await p.router.replace(path + '&source=repeat'); await settle();
        await p.choose(lang); assert.equal(p.count(social), 1);
        wait.resolve({ body: { code: 200, token: 'fixture-login' } }); await settle();
        p.trace('登录回跳完成');
        assert.equal(p.route(), locked ? '/change-password' : '/user/profile');
        assert.equal(p.count('GET /getInfo'), 1);
        assert.equal(p.count(regular) + p.count(bind), 0);
        assert.equal(p.count('GET /getRouters'), locked ? 0 : 1);
      } finally { p.unmount(); }
    });
  }
}

test('R29 登录页完成预检后才带绑定标识进入注册页，两页分别确认', async () => {
  const wait = deferred<Reply>();
  const p = await page('/login?bindId=fixture-bind', 'zh-CN', { [check]: () => wait.promise });
  try {
    p.trace('登录预检');
    assert.equal(p.links().some(x => String(x).startsWith('/register')), false);
    wait.resolve({ body: valid }); await settle();
    p.trace('登录确认');
    assert.ok(p.links().includes(bound));
    await p.router.push(String(p.links().find(url => url === bound))); await settle();
    p.trace('从登录进入');
    assert.equal(p.count(check), 2);
    assert.ok(p.text().includes(p.s.t('auth.linkRegister')));
    p.fill(); await p.send();
    assert.equal(p.count(bind), 1);
    assert.equal(p.route(), '/login');
  } finally { p.unmount(); }
});

test('R29 登录预检失效不会继续携带旧标识，普通登录可恢复', async () => {
  const p = await page('/login?bindId=fixture-bind', 'en-US', { [check]: ok(invalid) });
  try {
    p.trace('登录预检失效');
    assert.equal(p.links().includes(bound), false);
    assert.equal(p.alerts().length, 1);
    await action(p, 'continue-login');
    assert.equal(p.route(), '/login');
    assert.ok(p.links().includes('/register'));
    update(p.fields()[0], 'fixture'); update(p.fields()[1], 'Demo-12');
    await p.send();
    assert.equal(p.route(), '/index');
    assert.equal(p.count('POST /login'), 1);
    assert.equal(p.count('POST /auth/bind/login'), 0);
  } finally { p.unmount(); }
});

test('R29 失败预检显式重试，旧参数晚到不能改变新结果', async () => {
  const old = deferred<Reply>();
  const p = await page(bound, 'zh-CN', { [check]: () => old.promise, 'GET /auth/checkBindId/next': network });
  try {
    await p.router.push('/register?bindId=next'); await settle();
    p.trace('新参数失败');
    assert.deepEqual(p.alerts(), [p.s.t('auth.checkFailed')]);
    p.handlers.set('GET /auth/checkBindId/next', ok({ code: 200, msg: 'next' }));
    await action(p, 'retry-callback');
    old.resolve({ body: invalid }); await settle();
    assert.deepEqual(p.alerts(), []);
    p.fill(); await p.send();
    assert.equal(p.count(bind), 1);
    assert.equal(JSON.parse(String(p.calls.find(c => c.url === '/auth/bind/register')!.data)).bindId, 'next');
    assert.equal(p.count('GET /auth/checkBindId/next'), 2);
    assert.deepEqual(p.errors, []);
  } finally { p.unmount(); }
});

for (const kind of ['social', 'error', 'binding', 'register', 'registerFailure']) {
  test('R29 离开注册页丢弃旧结果 ' + kind, async () => {
    const wait = deferred<Reply>();
    const path = kind === 'social' ? '/register?loginId=fixture' : kind === 'error' ? '/register?errorId=fixture' : kind === 'binding' ? bound : '/register';
    const key = kind === 'social' ? social : kind === 'error' ? error : kind === 'binding' ? check : regular;
    const p = await page(path, 'en-US', { [key]: () => wait.promise });
    try {
      let pending;
      if (key === regular) { p.fill(); pending = p.send(); await settle(); }
      assert.equal(p.count(key), 1);
      await p.router.push('/login?source=elsewhere'); await settle();
      const before = p.urls();
      wait.resolve({ body: kind === 'social' ? { code: 200, token: 'late-fixture' } :
        kind === 'register' ? { code: 200 } : { code: 500, msg: 'Late fixture' } });
      await pending; await settle();
      p.trace('离开后' + kind);
      assert.deepEqual(p.urls(), before);
      assert.equal(p.route(), '/login?source=elsewhere');
      assert.equal(!!p.s.user.token, false);
      assert.deepEqual([...p.errors, ...p.alerts(), ...p.successes], []);
    } finally { p.unmount(); }
  });
}

test('R29 回跳请求失败后显式重试，外部重定向回落首页', async () => {
  const p = await page('/register?loginId=fixture&redirect=//example.invalid', 'en-US', { [social]: network });
  try {
    p.trace('登录回跳失败');
    assert.deepEqual(p.errors, []);
    assert.deepEqual(p.alerts(), [p.s.t('request.network')]);
    p.handlers.set(social, ok({ code: 200, token: 'second-fixture' }));
    await action(p, 'retry-callback');
    assert.equal(p.count(social), 2);
    assert.equal(p.route(), '/index');
  } finally { p.unmount(); }
});

test('R29 多值或空绑定参数不触发注册，非匹配的成功响应不放行', async () => {
  const p = await page('/register?bindId=one&bindId=two');
  try {
    assert.deepEqual(p.urls(), []);
    assert.equal(!!p.form(), false, '多个绑定参数无效');
    await p.router.push('/register?bindId='); await settle();
    assert.deepEqual(p.urls(), []);
    p.handlers.set(check, ok({ code: 200, msg: 'different' }));
    await p.router.push(bound); await settle();
    assert.deepEqual(p.urls(), [check]);
    assert.equal(!!p.form(), false, '无法核实绑定时不放行');
  } finally { p.unmount(); }
});

test('R29 绑定提交业务失败刷新验证码，保持绑定且允许重新操作', async () => {
  const p = await page(bound, 'zh-CN', { [bind]: ok({ code: 500, msg: 'Fixture rejected' }) });
  try {
    p.fill(); await p.send(); p.trace('绑定业务失败');
    assert.deepEqual(p.errors, []);
    assert.deepEqual(p.alerts(), ['Fixture rejected']);
    assert.ok(p.form());
    assert.equal(p.count(captcha), 2);
    p.handlers.set(bind, ok({ code: 200 }));
    await p.send();
    assert.equal(p.count(bind), 2);
    assert.equal(p.count(regular), 0);
    assert.equal(p.route(), '/login');
  } finally { p.unmount(); }
});

test('R29 注册页文档、官网、版权与隐私链接分开显示，匿名不读通用配置', async () => {
  const p = await page('/register');
  try {
    p.trace('站点缺省');
    for (const link of ['https://fastbee.cn/doc', 'https://fastbee.cn', 'https://fastbee.cn/privacy-policy.html']) {
      assert.ok(p.links().includes(link), link);
    }
    assert.ok(p.nodes().some(n => n.type === 'footer'));
    assert.deepEqual(p.urls(), [captcha]);
  } finally { p.unmount(); }
});

test('R29 注册外框显式布尔开关独立，异常和缺省回落为展示', async () => {
  const frame = await component('components/AuthFrame.vue');
  for (const site of [undefined, null, 'invalid', { document: 0, website: 'false', copyRight: [] },
    ...Array.from({ length: 8 }, (_, n) => ({ document: !!(n & 1), website: !!(n & 2), copyRight: !!(n & 4) }))]) {
    const f = harness(); await f.router.push('/register');
    const m = mountMemory(frame, f.s, { title: 'Fixture', registration: true, site });
    try {
      m.mount(); await settle();
      const shown = (key: string) => !site || typeof site !== 'object' || (site as Record<string, unknown>)[key] !== false;
      const links = all(m.container).filter(n => n.type === 'a').map(n => n.props.href);
      assert.equal(links.includes('https://fastbee.cn/doc'), shown('document'));
      assert.equal(links.includes('https://fastbee.cn'), shown('website'));
      assert.equal(all(m.container).some(n => n.props.class === 'copyright'), shown('copyRight'));
      assert.equal(f.calls.length, 0);
    } finally { m.unmount(); }
  }
});

test('R29 验证码加载失败禁止提交，刷新后只使用新验证码', async () => {
  const p = await page('/register', 'en-US', { [captcha]: network });
  try {
    assert.deepEqual(p.alerts(), [p.s.t('auth.captchaUnavailable')]);
    p.fill(); await p.send();
    assert.equal(p.count(regular), 0);
    p.handlers.set(captcha, ok({ code: 200, captchaEnabled: true, uuid: 'replacement' }));
    await click(p.find(n => n.props.class === 'captcha-button'));
    assert.deepEqual(p.alerts(), []);
    assert.equal(p.fields()[4].props.modelValue, '');
    p.fill(); await p.send();
    const write = p.calls.find(c => c.url === '/iot/tool/register');
    assert.equal(JSON.parse(String(write?.data)).uuid, 'replacement');
    assert.equal(p.count(regular), 1);
    assert.equal(p.route(), '/login');
  } finally { p.unmount(); }
});

test('R29 回跳重试连点只发一次，成功后走现有登录导航', async () => {
  const wait = deferred<Reply>();
  const p = await page('/register?loginId=fixture', 'en-US', { [social]: network });
  try {
    p.handlers.set(social, () => wait.promise);
    const retry = p.find(n => n.props['data-action'] === 'retry-callback');
    await Promise.all([click(retry), click(retry)]);
    assert.equal(p.count(social), 2);
    wait.resolve({ body: { code: 200, token: 'second-fixture' } }); await settle();
    assert.equal(p.route(), '/index');
    assert.equal(p.count('GET /getInfo'), 1);
  } finally { p.unmount(); }
});

test('R29 提交中改为新绑定参数，迟到成功不替换新表单', async () => {
  const wait = deferred<Reply>();
  const p = await page(bound, 'zh-CN', { [bind]: () => wait.promise, 'GET /auth/checkBindId/next': ok({ code: 200, msg: 'next' }) });
  try {
    p.fill(); const request = p.send(); await settle();
    await p.router.push('/register?bindId=next'); await settle();
    wait.resolve({ body: { code: 200 } }); await request;
    assert.equal(p.route(), '/register?bindId=next');
    assert.deepEqual(p.successes, []);
    assert.equal(p.count(bind), 1);
    assert.equal(p.count('GET /auth/checkBindId/next'), 1);
    assert.ok(p.form());
  } finally { p.unmount(); }
});

test('R29 登录页有效绑定沿用绑定登录，失效预检不会触发该写入', async () => {
  const p = await page('/login?bindId=fixture-bind', 'zh-CN', { 'POST /auth/bind/login': ok({ code: 200, token: 'fixture' }) });
  try {
    assert.ok(p.text().includes(p.s.t('auth.bind')));
    update(p.fields()[0], 'sample'); update(p.fields()[1], 'Demo-12');
    await p.send(); p.trace('绑定登录');
    assert.equal(p.count(check), 1);
    assert.equal(p.count('POST /auth/bind/login'), 1);
    assert.equal(p.count('POST /login'), 0);
    assert.equal(p.route(), '/index');
  } finally { p.unmount(); }
});

test('R29 过期登录回跳与无消息结果统一使用可恢复的双语提示', async () => {
  const p = await page('/register?loginId=fixture', 'en-US', { [social]: ok({ code: 502, msg: '数据错误' }) });
  try {
    assert.deepEqual(p.alerts(), [p.s.t('auth.loginFailed')]);
    assert.deepEqual(p.errors, []);
    await p.choose('zh-CN');
    assert.deepEqual(p.alerts(), [p.s.t('auth.loginFailed')]);
    assert.deepEqual(p.urls(), [social]);
    await action(p, 'continue-register');
    assert.ok(p.form());
    assert.equal(p.count(regular), 0);
  } finally { p.unmount(); }
});
