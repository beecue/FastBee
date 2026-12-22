import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { harness } from './harness';
import { mountMemory, textOf } from './memory-renderer';
import { all, click, component, settle, update } from './r13-fixture';

type Locale = 'zh-CN' | 'en-US';
type Path = 'regular' | 'binding';
type Failure = 'NAME_TAKEN' | 'PHONE_TAKEN' | 'SAVE_FAILED' | 'CLOSED' | 'BAD_CAPTCHA' | 'EXPIRED_CAPTCHA' | 'EXPIRED';
type Receipt = { code: number; msg: string };
const locales: Locale[] = ['zh-CN', 'en-US'];
const endpoints = { regular: '/iot/tool/register', binding: '/auth/bind/register' };
const other = (lang: Locale) => lang === 'zh-CN' ? 'en-US' : 'zh-CN';

// 联合复核读取 R34RegistrationI18nTest 输出的失败回执。单独执行时只验证合成消息的透传。
const receipts: Record<string, Receipt> | undefined = process.env.R34_RECEIPTS
  ? JSON.parse(readFileSync(process.env.R34_RECEIPTS, 'utf8')) : undefined;
function failure(path: Path, kind: Failure, language: Locale): Receipt {
  if (receipts) {
    const result = receipts[[path, kind, language].join('/')];
    assert.ok(result && typeof result.msg === 'string');
    assert.equal(result.code, kind === 'EXPIRED' ? 409 : 500);
    return result;
  }
  return { code: kind === 'EXPIRED' ? 409 : 500,
    msg: language === 'en-US' ? 'Example registration error' : '模拟注册错误' };
}

async function page(path: Path, lang: Locale, kind: Failure) {
  const f = harness({ components: { register: await component('views/register.vue') } });
  const { s, router, handlers } = f;
  const binding = path === 'binding';
  const id = crypto.randomUUID();
  const password = 'A9' + crypto.randomUUID().slice(0, 10);
  const username = "demo'O{1}";
  let captchaCount = 0, uuid = '', code = '', checkCount = 0;
  const posts: Array<{ language: string; matched: boolean; reply: Receipt }> = [];
  const successes: string[] = [];
  s.ui.success = msg => successes.push(msg);
  handlers.set('GET /auth/checkBindId/' + id, () => {
    checkCount++;
    return { body: { code: 200, msg: id } };
  });
  handlers.set('GET /captchaImage', () => {
    captchaCount++;
    uuid = crypto.randomUUID();
    code = crypto.randomUUID();
    return { body: { code: 200, captchaEnabled: true, uuid } };
  });
  handlers.set('POST ' + endpoints[path], config => {
    const language = String(config.headers.get('language'));
    const body = JSON.parse(String(config.data));
    const matched = body.username === username && body.phonenumber === '10000000000' &&
      body.password === password && body.confirmPassword === password && body.code === code &&
      body.uuid === uuid && (binding ? body.bindId === id : !('bindId' in body));
    const reply = failure(path, kind, language as Locale);
    posts.push({ language, matched, reply });
    return { body: reply };
  });
  await s.setLanguage(lang);
  await router.push(binding ? '/register?bindId=' + id : '/register');
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), s);
  m.mount(); await settle();
  const nodes = () => all(m.container);
  const form = () => nodes().find(n => typeof n.props.onSubmit === 'function');
  const fields = () => nodes().filter(n => typeof n.props['onUpdate:modelValue'] === 'function' && n.props.class !== 'language-select');
  const alerts = () => nodes().filter(n => n.props.type === 'error' && n.props.title).map(n => n.props.title);
  const fill = (name = username, secret = password) => {
    const inputs = fields();
    assert.equal(inputs.length, 6);
    [name, '10000000000', secret, secret, code, true].forEach((value, i) => update(inputs[i], value));
  };
  const send = async () => {
    const submit = form()?.props.onSubmit;
    assert.ok(typeof submit === 'function');
    const event = { preventDefault() {} };
    await Promise.all([submit(event), submit(event)]);
    await settle();
  };
  const choose = async (next: Locale) => {
    const select = nodes().find(n => n.props.class === 'language-select');
    assert.ok(select && typeof select.props.onChange === 'function');
    const previous = f.calls.length;
    await select.props.onChange(next); await settle();
    assert.equal(s.preferences.language, next);
    assert.equal(f.calls.length, previous);
  };
  const state = () => ({
    language: s.preferences.language, binding: router.currentRoute.value.query.bindId === id,
    path: router.currentRoute.value.path, posts: posts.length, checks: checkCount, captchas: captchaCount,
    title: nodes().filter(n => n.type === 'h1').map(textOf).join('').trim(), form: !!form(), alerts: alerts(),
    notifications: f.errors.length + f.warnings.length + successes.length, anonymous: !s.user.token &&
      f.calls.every(c => !c.headers.has('Authorization')), requests: f.calls.length,
    headers: f.calls.map(c => String(c.headers.get('language'))),
  });
  return { ...m, s, posts, nodes, fields, fill, send, choose, state, refill: () => update(fields()[4], code) };
}

const source = receipts ? 'Java' : '合成';
for (const path of ['regular', 'binding'] as const) {
  const binding = path === 'binding';
  const failures: Failure[] = ['NAME_TAKEN', 'PHONE_TAKEN', 'SAVE_FAILED', 'BAD_CAPTCHA', 'EXPIRED_CAPTCHA'];
  if (binding) failures.push('CLOSED');
  for (const lang of locales) {
    for (const kind of failures) {
      test('R34 REG-19 ' + path + ' ' + kind + ' ' + lang + ' 同页切语并重试', async () => {
        const p = await page(path, lang, kind);
        try {
          p.fill();
          const history: ReturnType<typeof p.state>[] = [];
          // 第一次提交后切语，再用新验证码连续重试。每次双击只应发送一次。
          for (const current of [lang, other(lang), other(lang)] as const) {
            if (history.length === 1) await p.choose(current);
            if (history.length) p.refill();
            await p.send();
            const view = p.state();
            const n = history.length + 1;
            assert.equal(view.posts, n);
            const post = p.posts[n - 1];
            assert.equal(post.language, current);
            assert.ok(post.matched && view.form && view.anonymous);
            assert.equal(view.binding, binding);
            assert.equal(view.path, '/register');
            assert.equal(view.title, p.s.t(binding ? 'auth.linkRegister' : 'auth.register'));
            assert.deepEqual(view.alerts, [post.reply.msg]);
            assert.equal(view.notifications, 0);
            assert.equal(view.captchas, n + 1);
            assert.equal(view.checks, Number(binding));
            assert.equal(view.requests, n * 2 + 1 + Number(binding));
            assert.deepEqual(view.headers.slice(-2), [current, current]);
            assert.ok(p.fields()[4].props.modelValue === '' && p.fields()[5].props.modelValue === true);
            history.push(view);
          }
          console.log('R34-PAGE', JSON.stringify({ path, kind, lang, source, history }));
          for (const post of p.posts) {
            assert.equal(/[\u4e00-\u9fff]/.test(post.reply.msg), post.language === 'zh-CN');
          }
        } finally { p.unmount(); }
      });
    }

    const invalid = [
      ['EMPTY_NAME', '', undefined, 'validation.required'],
      ['EMPTY_PASSWORD', undefined, '', 'validation.required'],
      ['SHORT_NAME', 'x', undefined, 'validation.username'],
      ['LONG_NAME', 'x'.repeat(21), undefined, 'validation.username'],
      ['SHORT_PASSWORD', undefined, 'A9xx', 'validation.registerPasswordLength'],
      ['LONG_PASSWORD', undefined, 'A9' + 'x'.repeat(19), 'validation.registerPasswordLength'],
    ] as const;
    for (const [kind, name, secret, key] of invalid) {
      test('R34 REG-19 ' + path + ' ' + kind + ' ' + lang + ' 客户端拦截', async () => {
        const p = await page(path, lang, 'NAME_TAKEN');
        try {
          p.fill(name, secret); await p.send();
          const view = p.state();
          assert.deepEqual(view.alerts, [p.s.t(key)]);
          assert.equal(view.posts + view.notifications, 0);
          assert.equal(view.requests, 1 + Number(binding));
          assert.ok(view.form && view.anonymous && view.binding === binding);
          assert.equal(view.captchas, 1);
          console.log('R34-PAGE', JSON.stringify({ path, kind, lang, source: '客户端', view }));
        } finally { p.unmount(); }
      });
    }

    if (binding) test('R34 REG-19 绑定预检后过期 ' + lang + ' 允许继续普通注册', async () => {
      const p = await page(path, lang, 'EXPIRED');
      try {
        p.fill(); await p.send();
        const view = p.state();
        assert.deepEqual(view.alerts, [p.s.t('auth.linkExpired')]);
        assert.ok(view.anonymous && !view.form && view.binding);
        assert.equal(view.notifications, 0);
        assert.equal(view.captchas, 1);
        assert.equal(view.checks, 1);
        assert.equal(view.posts, 1);
        assert.ok(p.posts[0].matched && p.posts[0].language === lang);
        assert.deepEqual(view.headers, [lang, lang, lang]);
        const button = p.nodes().find(n => n.props['data-action'] === 'continue-register');
        assert.ok(button); await click(button); await settle();
        const again = p.state();
        assert.ok(again.form && !again.binding && again.anonymous);
        assert.equal(again.captchas, 2);
        assert.equal(again.posts, 1);
        assert.equal(again.requests, 4);
        assert.deepEqual(again.alerts, []);
        console.log('R34-PAGE', JSON.stringify({ path, kind: 'EXPIRED', lang, source, view, again }));
      } finally { p.unmount(); }
    });
  }
}
