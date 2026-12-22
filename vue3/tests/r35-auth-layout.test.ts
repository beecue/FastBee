import assert from 'node:assert/strict';
import { test } from 'node:test';
import { defineComponent, h, nextTick } from 'vue';
import { RouterView } from 'vue-router';
import { harness, type Reply } from './harness';
import { mountMemory, textOf } from './memory-renderer';
import { all, component, deferred, settle, update } from './r13-fixture';
import { MemoryStorage } from '../src/utils/storage';

const routes = [
  { name: '登录', url: '/login', endpoint: '/login' },
  { name: '绑定登录', url: '/login', endpoint: '/auth/bind/login' },
  { name: '注册', url: '/register', endpoint: '/iot/tool/register' },
  { name: '绑定注册', url: '/register', endpoint: '/auth/bind/register' },
] as const;

for (const lang of ['zh-CN', 'en-US'] as const) {
  const other = lang === 'zh-CN' ? 'en-US' : 'zh-CN';
  for (const dark of [false, true]) {
    for (const { name, url, endpoint } of routes) {
      test('R35 REG-21 ' + name + ' ' + lang + (dark ? ' 深色' : ' 浅色') + ' 提交中切语并重绘', async () => {
        const storage = new MemoryStorage();
        storage.setItem('language', lang);
        storage.setItem('fastbee.preferences', JSON.stringify({ dark }));
        const { router, s, calls, handlers, errors, warnings } = harness({
          storage, components: { login: await component('views/login.vue'), register: await component('views/register.vue') },
        });
        const register = url === '/register', bound = endpoint.startsWith('/auth/');
        const id = crypto.randomUUID(), check = '/auth/checkBindId/' + id;
        const username = crypto.randomUUID().slice(0, 8), password = 'A9' + crypto.randomUUID().slice(0, 10);
        const code = crypto.randomUUID(), uuid = crypto.randomUUID();
        const entered = deferred<void>(), pending = deferred<Reply>();
        handlers.set('GET ' + check, () => ({ body: { code: 200, msg: id } }));
        handlers.set('GET /captchaImage', () => ({ body: { code: 200, captchaEnabled: true, uuid } }));
        handlers.set('POST ' + endpoint, () => { entered.resolve(); return pending.promise; });
        await router.push({ path: url, query: { bindId: bound ? id : undefined, redirect: '/user/profile' } });
        const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), s);
        const nodes = () => all(m.container);
        const fields = () => nodes().filter(n => typeof n.props['onUpdate:modelValue'] === 'function' && n.props.class !== 'language-select');
        const count = (target: string) => calls.filter(c => c.url === target).length;
        try {
          m.mount(); await settle();
          assert.equal(s.preferences.dark, dark);
          assert.equal(s.preferences.language, lang);
          const initial = fields();
          const values = register ? [username, '10000000000', password, password, code, true] : [username, password, code, true];
          assert.equal(initial.length, values.length);
          values.forEach((v, i) => update(initial[i], v));
          const submit = nodes().find(n => typeof n.props.onSubmit === 'function')?.props.onSubmit;
          assert.ok(typeof submit === 'function');
          const event = { preventDefault() {} };
          const waiting = submit(event);
          await entered.promise;
          const tool = nodes().find(n => n.props.class === 'language-select');
          assert.ok(tool && typeof tool.props.onChange === 'function');
          await tool.props.onChange(other);
          await nextTick(); await submit(event); await settle();
          assert.equal(s.preferences.language, other);
          assert.equal(s.preferences.dark, dark);
          assert.ok(initial.every((n, i) => n === fields()[i] && n.props.modelValue === values[i]));
          assert.equal(count(endpoint), 1);
          const post = calls.find(c => c.url === endpoint)!;
          const body = JSON.parse(String(post.data));
          assert.ok(!post.headers.has('Authorization') && post.headers.get('language') === lang);
          assert.ok(body.username === username && body.password === password && body.code === code && body.uuid === uuid);
          assert.ok(bound ? body.bindId === id : !body.bindId);
          const message = 'Controlled rejection ' + 'X'.repeat(120);
          pending.resolve({ body: { code: 500, msg: message } });
          await waiting; await settle();
          assert.equal(count('/captchaImage'), 2);
          assert.equal(count(check), Number(bound));
          assert.equal(calls.length, 3 + Number(bound));
          assert.equal(calls.at(-1)?.headers.get('language'), other);
          assert.equal(warnings.length + errors.length, 0);
          assert.equal(nodes().filter(n => n.props.role === 'alert' && n.props.title === message).length, 1);
          assert.ok(fields().every((n, i) => n.props.modelValue === (i === values.length - 2 ? '' : values[i])));
          assert.ok(!s.user.token && router.currentRoute.value.path === url);
          assert.equal(router.currentRoute.value.query.redirect, '/user/profile');
          assert.equal(nodes().filter(n => n.type === 'h1').length, 1);
          assert.ok(nodes().some(n => n.props.class === 'auth-brand' && textOf(n).includes('FastBee')));
          assert.ok(nodes().some(n => n.props.class === 'auth-scene' && n.props.alt === ''));
          assert.equal(nodes().filter(n => n.props.href === 'https://fastbee.cn/privacy-policy.html').length, Number(register));
        } finally { pending.resolve({ body: { code: 500 } }); m.unmount(); }
      });
    }
  }

  test('R35 REG-20 ' + lang + ' 站点入口开关不移除品牌和语言工具', async () => {
    const frame = await component('components/AuthFrame.vue');
    for (let mask = 0; mask < 8; mask++) {
      const f = harness();
      await f.s.setLanguage(lang);
      await f.router.push('/register');
      const site = { document: !!(mask & 1), website: !!(mask & 2), copyRight: !!(mask & 4) };
      const m = mountMemory(frame, f.s, { title: f.s.t('auth.register'), registration: true, site });
      try {
        m.mount(); await settle();
        const nodes = all(m.container);
        const brand = nodes.filter(n => n.props.class === 'auth-brand');
        assert.equal(brand.length, 1);
        assert.equal(brand[0].type, site.website ? 'a' : 'span');
        assert.ok(textOf(brand[0]).includes('FastBee'));
        assert.equal(nodes.filter(n => n.props.class === 'language-select').length, 1);
        assert.equal(nodes.filter(n => n.props.href === 'https://fastbee.cn').length, site.website ? 2 : 0);
        assert.equal(nodes.some(n => n.props.href === 'https://fastbee.cn/doc'), site.document);
        assert.equal(nodes.some(n => n.props.class === 'copyright'), site.copyRight);
        assert.equal(nodes.some(n => n.type === 'footer'), !!mask);
        assert.equal(f.calls.length, 0);
        assert.ok(m.text().includes(f.s.t('auth.platform')));
      } finally { m.unmount(); }
    }
  });
}
