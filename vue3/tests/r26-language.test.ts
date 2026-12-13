import { test } from 'node:test';
import assert from 'node:assert/strict';
import { CanceledError } from 'axios';
import { harness, info, type Reply } from './harness';
import { compileClient, mountMemory, settle, textOf, type MemoryNode } from './memory-renderer';
import { createSystemLanguageApi } from '../src/api/admin/system/language';
import { ApiError } from '../src/utils/security';
import { preferenceReplies } from './r27-preferences';

const savePath = 'POST /app/preferences/addOrUpdate';
const menusPath = 'GET /getRouters';
const listPath = 'GET /app/language/list';
// 与 R26LanguagePreferenceTest 中控制器的 Jackson 回执逐字段核对。
const row = { id: 7, language: 'en-US', country: 'US', timeZone: null, createBy: null, createTime: null, langName: 'English' };
const saved = { code: 0, data: 1, msg: '' };
const detail = { code: 0, data: row, msg: '' };
const menu = (title: string) => [{ path: '/translated', component: 'fixture/index', meta: { title } }];
const menuReply = (title: string) => ({ body: { code: 200, data: menu(title) } });
const writes = (f: ReturnType<typeof harness>) => f.calls.filter(c => c.url === '/app/preferences/addOrUpdate');
function pending() {
  let resolve!: (reply: Reply) => void;
  const promise = new Promise<Reply>(accept => { resolve = accept; });
  return { promise, resolve };
}
function nodes(node: MemoryNode): MemoryNode[] { return [node, ...node.children.flatMap(nodes)]; }
async function click(root: MemoryNode, name: string) {
  const button = nodes(root).filter(x => x.type === 'button' && textOf(x).trim() === name && !x.props.disabled).at(-1);
  assert.ok(button, name);
  await (button.props.onClick as () => unknown)();
  await settle();
}
async function loggedIn() {
  const f = harness({ token: 'fixture', menus: menu('初始') });
  await f.router.push('/translated?x=a%20b#tab');
  f.handlers.set(savePath, () => ({ body: saved }));
  const initialPath = f.router.currentRoute.value.fullPath;
  assert.equal(f.router.currentRoute.value.path, '/translated');
  assert.equal(f.router.currentRoute.value.query.x, 'a b');
  assert.equal(f.router.currentRoute.value.hash, '#tab');
  return { ...f, initialPath };
}

test('R26 仅五个 CommonResult 接口支持数字 0，同时接受原 200', async () => {
  const f = harness({ token: 'fixture', guarded: false });
  const api = createSystemLanguageApi(f.s.http);
  for (const code of [0, 200]) {
    const updated = { ...saved, code };
    f.handlers.set('GET /app/language/7', () => ({ body: { ...detail, code } }));
    for (const path of ['POST /app/language', 'PUT /app/language', 'DELETE /app/language/7', savePath]) {
      f.handlers.set(path, () => ({ body: updated }));
    }
    assert.deepEqual((await api.getLanguage(7)).data, row);
    for (const send of [() => api.addLanguage(row), () => api.updateLanguage(row), () => api.delLanguage(7),
      () => api.addOrUpdate({ language: 'en-US' })]) assert.deepEqual(await send(), updated);
  }
  assert.deepEqual(f.errors, []);
});

test('R26 分页、导入、普通接口、下载不接受 0，保留 HTTP 失败、取消和非成功业务码', async () => {
  const f = harness({ token: 'fixture', guarded: false });
  const api = createSystemLanguageApi(f.s.http);
  f.handlers.set(listPath, () => ({ body: { code: 200, rows: [row], total: 1 } }));
  assert.deepEqual((await api.listLanguage({})).rows, [row]);
  for (const key of [listPath, 'GET /getInfo', 'POST /system/translate/import?type=menu']) {
    f.handlers.set(key, () => ({ body: saved }));
  }
  await assert.rejects(api.listLanguage({}), ApiError);
  await assert.rejects(f.s.api.info(), ApiError);
  await assert.rejects(api.importTranslate({}, 'menu'), ApiError);
  f.handlers.set('POST /system/translate/export?type=menu&isSource=false', () => ({
    body: new Blob([JSON.stringify(saved)], { type: 'application/json' }),
  }));
  await assert.rejects(api.exportTranslate('menu', false), ApiError);
  assert.deepEqual(f.saved, []);
  f.handlers.set('POST /system/translate/import?type=menu', () => ({ body: { code: 200 } }));
  assert.equal((await api.importTranslate({}, 'menu')).code, 200);
  const file = new Blob(['fixture'], { type: 'application/octet-stream' });
  f.handlers.set('POST /system/translate/export?type=menu&isSource=false', () => ({ body: file }));
  assert.equal(await api.exportTranslate('menu', false), file);
  for (const bad of [{ code: 500, msg: 'fixture' }, { code: '0' }, { code: null }, {}, null]) {
    f.handlers.set('GET /app/language/7', () => ({ body: bad }));
    await assert.rejects(api.getLanguage(7), ApiError);
  }
  f.handlers.set('GET /app/language/7', () => ({ status: 503, body: saved }));
  await assert.rejects(api.getLanguage(7), (e: unknown) => e instanceof ApiError && e.code === 503);
  const errors = f.errors.length;
  f.handlers.set('GET /app/language/7', () => { throw new CanceledError(); });
  await assert.rejects(api.getLanguage(7), CanceledError);
  assert.equal(f.errors.length, errors);
});

test('R26 实际语言选择只在已登录且已就绪、无需改密时写回，保留本地和字典语义', async () => {
  const f = harness({ guarded: false });
  const m = mountMemory(await compileClient('components/LanguageSwitch.vue'), f.s);
  try {
    m.mount(); await settle();
    const toggle = nodes(m.container).find(x => x.props.class === 'language-select');
    assert.ok(toggle);
    const change = toggle.props.onChange as (value: string) => Promise<void>;
    await change('en'); assert.equal(f.s.preferences.language, 'en-US');
    f.s.user.begin('fixture', f.storage); await change('bad');
    assert.equal(f.storage.getItem('language'), 'zh-CN');
    f.s.user.apply(info(true), f.storage); await change('en-US');
    assert.equal(writes(f).length, 0);
    f.s.user.apply(info(), f.storage);
    f.handlers.set(savePath, () => ({ body: saved }));
    f.s.dictionaries.values.unit = [];
    await change('zh-CN');
    assert.equal(f.s.dictionaries.values.unit, undefined);
    assert.equal(f.s.i18n.global.locale.value, 'zh-CN');
    assert.equal(f.storage.getItem('language'), 'zh-CN');
    assert.equal(writes(f).length, 1);
    const call = writes(f)[0]!;
    assert.equal(call.method, 'post');
    assert.deepEqual(JSON.parse(String(call.data)), { language: 'zh-CN' });
    assert.equal(call.headers.get('language'), 'zh-CN');
    await f.s.ensureMenus(); await f.s.ensureMenus();
    assert.equal(writes(f).length, 1);
    assert.deepEqual(f.warnings, []);
  } finally { m.unmount(); }
});

test('R26 同一用户切换写回串行，旧菜单后到不覆盖新路径、标签和字典', async () => {
  const f = await loggedIn(), firstSave = pending(), firstMenu = pending();
  const values: string[] = [];
  let call = 0, write = 0;
  f.handlers.set(savePath, async config => {
    const value = JSON.parse(String(config.data)).language;
    const result = ++write === 1 ? await firstSave.promise : { body: saved };
    values.push(value);
    return result;
  });
  f.handlers.set(menusPath, () => ++call === 1 ? firstMenu.promise : menuReply('最后中文'));
  assert.equal(writes(f).length, 0);
  const first = f.s.setLanguage('en-US'); await settle();
  const last = f.s.setLanguage('zh-CN'); await settle();
  assert.equal(call, 2); assert.equal(writes(f).length, 1);
  firstSave.resolve({ body: saved }); await last;
  assert.deepEqual(values, ['en-US', 'zh-CN']);
  f.s.dictionaries.values.unit = [];
  firstMenu.resolve(menuReply('Stale menu')); await first;
  assert.equal(f.router.currentRoute.value.fullPath, f.initialPath);
  assert.equal(f.router.currentRoute.value.meta.title, '最后中文');
  assert.equal(f.s.tags.visited.find(t => t.path === '/translated')?.title, '最后中文');
  assert.equal(f.s.menus.entries[0]?.title, '最后中文');
  assert.deepEqual(f.s.dictionaries.values.unit, []);
  assert.equal(f.s.preferences.language, 'zh-CN');
  assert.equal(f.storage.getItem('language'), 'zh-CN');
  assert.deepEqual(f.warnings, []);
});

test('R26 连续往返保留最后选择，旧失败不误报，菜单失败不撤销本地或登录', async () => {
  const f = await loggedIn(), old = pending();
  f.handlers.set(savePath, () => writes(f).length === 1 ? old.promise : { body: saved });
  const first = f.s.setLanguage('en-US'); await settle();
  const middle = f.s.setLanguage('zh-CN'); await settle();
  f.handlers.set(menusPath, () => { throw Error('temporary'); });
  const last = f.s.setLanguage('en-US'); await settle();
  old.resolve({ body: { code: 500, msg: 'obsolete' } });
  await Promise.all([first, middle, last]);
  assert.deepEqual(writes(f).map(c => JSON.parse(String(c.data)).language), ['en-US', 'en-US']);
  assert.deepEqual(JSON.parse(String(writes(f).at(-1)!.data)), { language: 'en-US' });
  assert.ok(!f.errors.includes('obsolete')); assert.deepEqual(f.warnings, []);
  assert.equal(f.s.preferences.language, 'en-US'); assert.ok(f.s.user.ready && f.s.user.menusReady);
  assert.equal(f.router.currentRoute.value.fullPath, f.initialPath);
  assert.equal(f.s.menus.entries[0]?.title, '初始');
});

test('R26 失败保留本地选择，双语说明未同步，相同选择可重试', async () => {
  const f = await loggedIn();
  for (const language of ['en-US', 'zh-CN'] as const) {
    f.handlers.set(savePath, () => ({ body: { code: 500, msg: 'server fixture' } }));
    await f.s.setLanguage(language);
    assert.equal(f.storage.getItem('language'), language);
    assert.match(f.warnings.at(-1)!, language === 'zh-CN' ? /本地.*确认/ : /locally.*confirm/i);
    assert.equal(f.errors.length, 0);
    const length = writes(f).length, warned = f.warnings.length;
    f.handlers.set(savePath, () => ({ body: saved }));
    await f.s.setLanguage(language);
    assert.equal(writes(f).length, length + 1); assert.equal(f.warnings.length, warned);
  }
});

test('R26 偏好回执须能确认已保存或同值，未命中可从控件重试', async () => {
  const f = await loggedIn();
  const m = mountMemory(await compileClient('components/LanguageSwitch.vue'), f.s);
  try {
    m.mount(); await settle();
    for (const body of [{ code: 409, msg: 'write missed' }, { code: 0, data: 0, msg: '' }, { code: 0, data: null }]) {
      f.handlers.set(savePath, () => ({ body }));
      await f.s.setLanguage('en-US'); await settle();
      assert.ok(f.s.languageSyncFailed.value);
      assert.ok(m.text().includes(f.s.t('app.retry')));
      const count = writes(f).length;
      f.handlers.set(savePath, () => ({ body: { code: 0, data: 0, msg: 'Preferences are already up to date.' } }));
      await click(m.container, f.s.t('app.retry'));
      assert.equal(writes(f).length, count + 1);
      assert.equal(f.s.languageSyncFailed.value, false);
      assert.ok(!m.text().includes(f.s.t('app.retry')));
    }
  } finally { m.unmount(); }
});

test('R26 首次菜单在途时主动选择语言，旧菜单不参与安装', async () => {
  const f = harness({ token: 'fixture' });
  await f.s.ensureInfo();
  const wait = pending();
  let count = 0;
  f.handlers.set(menusPath, config => {
    if (++count === 1) return wait.promise;
    assert.equal(config.headers.get('language'), 'en-US');
    return menuReply('Current');
  });
  f.handlers.set(savePath, () => ({ body: saved }));
  const first = f.s.ensureMenus(); await settle();
  await f.s.setLanguage('en-US');
  wait.resolve(menuReply('旧标题')); await first;
  assert.equal(count, 2);
  assert.equal(f.s.menus.entries[0]?.title, 'Current');
  assert.equal(writes(f).length, 1);
});

test('R26 语言接口保留禁止访问、要求改密和会话失效的分流', async () => {
  for (const code of [401, 403, 'password'] as const) {
    const f = await loggedIn();
    f.handlers.set(savePath, () => ({ body: code === 'password' ? { code: 403, needChangePwd: true } : { code } }));
    await f.s.setLanguage('en-US'); await settle();
    if (code === 401) {
      assert.equal(f.s.user.token, '');
      assert.equal(f.router.currentRoute.value.path, '/login');
    } else if (code === 'password') {
      assert.equal(f.s.user.needChangePwd, true);
      assert.equal(f.router.currentRoute.value.path, '/change-password');
    } else {
      assert.ok(f.s.user.ready);
      assert.equal(f.router.currentRoute.value.fullPath, f.initialPath);
      assert.equal(f.s.languageSyncFailed.value, true);
    }
  }
});

for (const event of ['退出', '换用户', '强制改密']) {
  test('R26 切换期间' + event + '丢弃待写、迟到提示与菜单', async () => {
    const f = await loggedIn(), wait = pending(), stale = pending();
    f.handlers.set(savePath, () => wait.promise);
    f.handlers.set(menusPath, () => stale.promise);
    const one = f.s.setLanguage('en-US'); await settle();
    const two = f.s.setLanguage('zh-CN'); await settle();
    if (event === '退出') await f.s.logout();
    if (event === '换用户') {
      f.s.clearSession(); f.s.user.begin('fixture-next', f.storage);
      f.s.user.apply({ ...info(), user: { ...info().user, userId: 2 } }, f.storage);
      f.handlers.set(menusPath, () => menuReply('新用户菜单')); await f.s.ensureMenus();
    }
    if (event === '强制改密') await f.s.passwordRequired();
    wait.resolve({ body: { code: 500, msg: 'obsolete' } });
    stale.resolve(menuReply('错误的旧标题')); await Promise.all([one, two]); await settle();
    assert.equal(writes(f).length, 1); assert.deepEqual(f.warnings, []);
    assert.ok(!f.errors.includes('obsolete')); assert.notEqual(f.s.menus.entries[0]?.title, '错误的旧标题');
    if (event === '退出') { assert.equal(f.s.user.token, ''); assert.equal(f.router.currentRoute.value.path, '/login'); }
    if (event === '换用户') { assert.equal(f.s.user.user?.userId, 2); assert.equal(f.s.menus.entries[0]?.title, '新用户菜单'); }
    if (event === '强制改密') { assert.ok(f.s.user.needChangePwd); assert.equal(f.router.currentRoute.value.path, '/change-password'); }
  });
}

test('R26 第131号实际语言页详情回填、失败留在表单及新增编辑删除后刷新', async () => {
  const f = harness({ token: 'fixture', guarded: false });
  f.s.user.apply(info(false, ['*:*:*'], ['operator']), f.storage);
  f.s.ui.confirm = async () => true;
  const successes: string[] = [];
  f.s.ui.success = text => { successes.push(text); };
  let loads = 0;
  f.handlers.set(listPath, () => { loads++; return { body: { code: 200, rows: [row], total: 1 } }; });
  f.handlers.set('GET /app/language/7', () => ({ body: detail }));
  const m = mountMemory(await compileClient('views/system/app/lang.vue'), f.s);
  const inputs = () => nodes(m.container).filter(n => typeof n.props['onUpdate:modelValue'] === 'function' && n.props.autocomplete !== undefined);
  const press = (key: string) => click(m.container, f.s.t(key));
  try {
    m.mount(); await settle();
    const initial = loads; assert.ok(initial > 0);
    await press('admin.edit');
    assert.ok(inputs().some(n => n.props['model-value'] === 'English'));
    f.handlers.set('PUT /app/language', () => ({ body: { code: 500, msg: '受控编辑失败' } }));
    await press('app.save');
    assert.ok(m.text().includes('受控编辑失败')); assert.equal(loads, initial); assert.equal(successes.length, 0);
    f.handlers.set('PUT /app/language', () => ({ body: saved }));
    await press('app.save'); assert.equal(loads, initial + 1);
    await press('admin.add');
    const fields = inputs().slice(-4);
    assert.equal(fields.length, 4);
    ['English', 'en-US', 'US'].forEach((value, i) => (fields[i]!.props['onUpdate:modelValue'] as (value: string) => void)(value));
    f.handlers.set('POST /app/language', () => ({ body: { code: 500, msg: '受控新增失败' } }));
    await press('app.save');
    assert.ok(m.text().includes('受控新增失败')); assert.equal(loads, initial + 1);
    assert.equal(successes.length, 1);
    f.handlers.set('POST /app/language', () => ({ body: saved }));
    await press('app.save'); assert.equal(loads, initial + 2);
    f.handlers.set('DELETE /app/language/7', () => ({ body: { code: 500, msg: '受控删除失败' } }));
    await press('admin.remove');
    assert.equal(f.errors.at(-1), '受控删除失败'); assert.equal(loads, initial + 2);
    assert.equal(successes.length, 2);
    f.handlers.set('DELETE /app/language/7', () => ({ body: saved }));
    await press('admin.remove'); assert.equal(loads, initial + 3);
    assert.equal(successes.length, 3);
  } finally { m.unmount(); }
});

for (const lang of ['en-US', 'zh-CN'] as const) {
  const replies = preferenceReplies[lang];
  for (const kind of ['save', 'session', 'conflict'] as const) {
    test('R27 公共控件业务反馈与重试 ' + lang + ' ' + kind, async () => {
      const f = await loggedIn();
      if (lang === 'zh-CN') await f.s.setLanguage('en-US');
      const m = mountMemory(await compileClient('components/LanguageSwitch.vue'), f.s);
      try {
        m.mount(); await settle();
        const retry = () => nodes(m.container).find(n => n.type === 'button' && textOf(n).trim() === f.s.t('app.retry'));
        const change = nodes(m.container).find(n => n.props.class === 'language-select')!.props.onChange as (value: string) => Promise<void>;
        const body = replies[kind];
        f.handlers.set(savePath, () => ({ body }));
        const before = writes(f).length;
        await change(lang); await settle();
        const feedback = f.warnings.at(-1);
        console.log('R27-CONTROL', JSON.stringify({ lang, kind, body, message: feedback, title: retry()?.props.title,
          retry: !!retry(), request: JSON.parse(String(writes(f).at(-1)!.data)), local: f.storage.getItem('language') }));
        assert.equal(f.s.preferences.language, lang);
        assert.equal(f.storage.getItem('language'), lang);
        assert.deepEqual(f.errors, []);
        assert.equal(writes(f).length, before + 1);
        assert.equal(writes(f).at(-1)!.headers.get('language'), lang);
        assert.equal(feedback, body.msg);
        if (kind === 'conflict') {
          assert.equal(retry(), undefined);
          assert.equal(f.s.languageSyncFailed.value, false);
          return;
        }
        assert.equal(retry()?.props.title, feedback);
        f.handlers.set(savePath, () => ({ body: replies.session }));
        await click(m.container, f.s.t('app.retry'));
        assert.equal(writes(f).length, before + 2);
        assert.equal(retry()?.props.title, replies.session.msg);
        assert.equal(f.warnings.at(-1), replies.session.msg);
        f.handlers.set(savePath, () => ({ body: replies.same }));
        await click(m.container, f.s.t('app.retry'));
        assert.deepEqual(writes(f).slice(before).map(c => JSON.parse(String(c.data))), Array(3).fill({ language: lang }));
        assert.equal(retry(), undefined);
        assert.equal(f.router.currentRoute.value.fullPath, f.initialPath);
        assert.equal(f.warnings.length, 2);
      } finally { m.unmount(); }
    });
  }

  test('R27 无法确认的回执使用中性提示，异常内容不进入控件 ' + lang, async () => {
    const f = await loggedIn();
    const m = mountMemory(await compileClient('components/LanguageSwitch.vue'), f.s);
    const unknown = lang === 'zh-CN' ? /本地.*确认/ : /locally.*confirm/i;
    try {
      m.mount(); await settle();
      for (const response of [
        undefined, { status: 500, body: replies.session }, { body: { code: 0, data: 0, msg: '' } },
        { body: { code: 500, data: null, msg: 'Internal fixture detail' } },
        { body: { code: 500, data: null, msg: '<script>fixture</script>' } },
        { body: { code: 500, data: null, msg: '' } }, { body: { code: 500, msg: replies.save.msg } },
      ]) {
        f.handlers.set(savePath, () => { if (!response) throw Error('Private network fixture'); return response; });
        await f.s.setLanguage(lang); await settle();
        const button = nodes(m.container).find(n => n.type === 'button');
        const message = f.warnings.at(-1)!;
        console.log('R27-UNKNOWN', JSON.stringify({ lang, response: response ?? 'network', message, title: button?.props.title }));
        assert.match(message, unknown);
        assert.doesNotMatch(message, /fixture|<|server|未同步到服务器/i);
        assert.equal(button?.props.title, message);
        assert.equal(f.storage.getItem('language'), lang);
      }
      f.handlers.set(savePath, () => ({ body: saved }));
      await click(m.container, f.s.t('app.retry'));
      assert.equal(f.s.languageSyncFailed.value, false);
      assert.deepEqual(f.errors, []);
    } finally { m.unmount(); }
  });
}

for (const boundary of ['退出', '换用户', '改密', '新选择']) {
  test('R27 已显示的重试在' + boundary + '后清空，晚到结果不恢复旧提示', async () => {
    const f = await loggedIn();
    f.handlers.set(savePath, () => ({ body: preferenceReplies['en-US'].session }));
    await f.s.setLanguage('en-US');
    assert.equal(f.s.languageSyncFailed.value, true);
    const wait = pending();
    f.handlers.set(savePath, () => wait.promise);
    const old = f.s.setLanguage('en-US'); await settle();
    assert.equal(f.s.languageSyncFailed.value, false);
    let next: Promise<void> | undefined;
    if (boundary === '退出') await f.s.logout();
    if (boundary === '换用户') {
      f.s.clearSession(); f.s.user.begin('next', f.storage);
      f.s.user.apply({ ...info(), user: { ...info().user, userId: 2 } }, f.storage);
    }
    if (boundary === '改密') await f.s.passwordRequired();
    if (boundary === '新选择') {
      f.handlers.set(savePath, () => ({ body: saved }));
      next = f.s.setLanguage('zh-CN');
    }
    wait.resolve({ body: preferenceReplies['en-US'].save });
    await Promise.all([old, next]); await settle();
    assert.equal(f.warnings.length, 1);
    assert.equal(f.s.languageSyncFailed.value, false);
    if (boundary === '新选择') assert.equal(f.s.preferences.language, 'zh-CN');
  });
}
