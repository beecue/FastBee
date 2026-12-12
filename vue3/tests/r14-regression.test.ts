import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { harness, info, type Reply } from './harness';
import { controlledGlobals, mountMemory, type MemoryNode } from './memory-renderer';
import { all, click, component, componentNodes, deferred, frameNodes, settle, update, visible } from './r13-fixture';
import type { BackendMenu } from '../src/types';

const Root = defineComponent({ setup: () => () => h(RouterView) });
const post = 'system/post/index';
const srcA = 'https://controlled.invalid/a?raw=a%20b&n=1#section';
const srcB = 'https://controlled.invalid/b#second';
const urlA = '/external/One?x=1&x=2#first';
const urlC = '/work/posts?team=A%20B#filters';

function links(): BackendMenu[] {
  return [
    { path: 'controlled.invalid/a', name: 'One', component: 'InnerLink', meta: { title: '甲', link: srcA } },
    { path: 'controlled.invalid/b', name: 'Two', component: 'InnerLink', meta: { title: '乙', link: srcB } },
  ];
}
// 对应 SysMenuServiceImpl.buildMenus 的顶层内链和普通单菜单两种包装。
function roots(): BackendMenu[] {
  return [...links().map(child => ({ path: '/', component: 'Layout', meta: { title: child.meta!.title }, children: [child] })),
    { path: '/', component: 'Layout', query: '{"mode":"a b"}', children: [
      { path: 'posts', name: 'Posts', component: post, query: '{"mode":"a b"}', meta: { title: '岗位' } },
    ] }];
}
function work(): BackendMenu[] {
  return [{ path: '/frames', component: 'Layout', children: links() },
    { path: '/work', component: 'Layout', children: [
      { path: 'posts', component: post }, { path: 'other', component: post },
      { path: 'once', component: post, meta: { noCache: true } },
    ] }];
}

async function shell(menus: BackendMenu[], initial = '/index', topNav = true) {
  const restore = controlledGlobals();
  const layout = await component('layout/index.vue'), external = await component('layout/InnerLink.vue');
  const Post = await component('views/system/post/index.vue');
  const f = harness({ token: 'controlled', roles: ['general'], permissions: ['system:post:list','iot:device:add'],
    menus, components: { layout, admin: { 'iot/device/device-edit': Post } }, views: { [post]: Post }, external });
  f.handlers.set('GET /system/post/list', () => ({ body: { code: 200, rows: [], total: 0 } }));
  f.handlers.set('GET /system/dict/data/type/sys_normal_disable', () => ({ body: { code: 200, data: [] } }));
  const base = f.router.getRoutes();
  f.s.preferences.topNav = topNav;
  async function go(path: string) { await f.router.push(path); await settle(); }
  await go(initial);
  const m = mountMemory(Root, f.s), view = m.mount(), root = m.container;
  await settle();
  function get(predicate: (n: MemoryNode) => boolean, scope = root) {
    const node = all(scope).find(predicate);
    assert.ok(node);
    return node;
  }
  const top = () => get(n => n.props.mode === 'horizontal');
  async function select(path: string) {
    get(n => n.props['data-nav-path'] === path, top());
    (top().props.onSelect as (path: string) => void)(path);
    await settle();
  }
  async function side(path: string) {
    await click(get(n => n.props.index === path && typeof n.props.onClick === 'function', get(n => n.props.id === 'sidebar-menu')));
  }
  function frame(src: string) {
    const node = frameNodes(root).find(n => n.props.src === src);
    assert.ok(node, src);
    return node;
  }
  function field() {
    const row = get(n => n.props.label === f.s.t('fields.postCode'));
    return get(n => typeof n.props['onUpdate:modelValue'] === 'function', row);
  }
  function page() {
    const instance = componentNodes(view).find(n => n.component?.type === Post)?.component;
    assert.ok(instance, '真实岗位管理页');
    return instance;
  }
  async function command(name: string) {
    await (get(n => typeof n.props.onCommand === 'function').props.onCommand as (value: string) => Promise<void>)(name);
    await settle();
  }
  async function refresh() { await click(get(n => n.type === 'button' && n.props['aria-label'] === f.s.t('app.refresh'))); }
  return { ...f, base, layout, external, Post, root, m, top, go, select, side, frame, field, page, command, refresh,
    dispose() { m.unmount(); restore(); } };
}
type Shell = Awaited<ReturnType<typeof shell>>;

test('R14 OPT-24 多个根包装通过实际顶部导航分别进入内链并保留原基础壳和来源', async () => {
  const c = await shell(roots());
  try {
    const base = c.base.find(r => r.path === '/')!;
    for (const [path, src] of [['/external/One', srcA], ['/external/Two', srcB]] as const) {
      const child = c.router.getRoutes().filter(r => r.path === path);
      assert.equal(child.length, 1);
      assert.equal(child[0]!.components?.default === c.external, true);
      assert.equal(child[0]!.meta.link, src);
      await c.select(path);
      const current = c.router.currentRoute.value;
      assert.equal(current.name, 'menu:' + path);
      assert.ok(current.matched[0] === base && current.matched[1] === child[0]);
      assert.equal(c.top().props['default-active'], path);
      assert.ok(visible(c.frame(src)));
    }
    assert.equal(frameNodes(c.root).length, 2);
    assert.equal(visible(c.frame(srcA)), false);
    await c.go(urlA);
    assert.equal(c.router.currentRoute.value.fullPath, urlA);
    assert.deepEqual(c.router.currentRoute.value.query.x, ['1','2']);
  } finally { c.dispose(); }
});

test('R14 OPT-24 根单菜单保留查询，侧栏各入口独立且可达真实普通页和内链', async () => {
  const c = await shell(roots(), '/index', false);
  try {
    await c.side('/posts?mode=a+b');
    assert.equal(c.router.currentRoute.value.name, 'menu:/posts');
    assert.equal(c.router.currentRoute.value.query.mode, 'a b');
    assert.ok(c.page());
    await c.side('/external/Two');
    assert.ok(visible(c.frame(srcB)));
    await c.side('/external/One');
    assert.ok(visible(c.frame(srcA)));
    assert.equal(visible(c.frame(srcB)), false);
  } finally { c.dispose(); }
});

test('R14 OPT-24 已有目录下挂普通页，静态编辑入口、隐藏、未迁移、角色及撤权保持', async () => {
  const menus: BackendMenu[] = [{ path: '/iot', component: 'Layout', children: [
    { path: 'reports', component: post, roles: ['general'], permissions: ['system:post:list'], meta: { title: '报表' } },
    { path: 'hidden', hidden: true, component: post, meta: { title: '隐藏入口' } },
    { path: 'forbidden', component: post, roles: ['other'] },
    { path: 'missing', component: 'unknown/view' },
  ] }];
  const c = await shell(menus);
  try {
    const target = c.router.resolve('/iot/reports');
    assert.equal(target.name, 'menu:/iot/reports');
    assert.ok(target.matched[0] === c.base.find(r => r.path === '/iot'));
    assert.deepEqual(target.meta.roles, ['general']);
    assert.deepEqual(target.meta.permissions, ['system:post:list']);
    assert.equal(target.meta.title, '报表');
    assert.equal(c.router.resolve('/iot/device-edit').name, 'DeviceEdit');
    assert.equal(c.router.resolve('/iot/hidden').name, 'menu:/iot/hidden');
    assert.equal(c.m.text().includes('隐藏入口'), false);
    assert.equal(c.router.resolve('/iot/forbidden').name, 'NotFound');
    assert.equal(c.router.resolve('/iot/missing').name, 'NotFound');
    assert.ok(c.s.menus.deferred.includes('/iot/missing'));
    await c.select('/iot');
    await c.side('/iot/reports');
    assert.ok(c.page());
    await c.go('/index');
    c.s.user.permissions = ['iot:device:add'];
    await c.go('/iot/reports');
    assert.equal(c.router.currentRoute.value.path, '/401');
  } finally { c.dispose(); }
});

test('R14 OPT-24 语言重载、清理与换用户只释放本次子路由，静态记录身份不变', async () => {
  const c = await shell(roots(), urlA);
  try {
    for (const language of ['en-US','zh-CN']) {
      await c.s.setLanguage(language);
      await settle();
      assert.equal(c.router.currentRoute.value.fullPath, urlA);
      assert.equal(c.router.getRoutes().filter(r => r.path === '/external/One').length, 1);
      assert.ok(visible(c.frame(srcA)));
    }
    c.handlers.set('GET /getRouters', () => ({ body: { code: 200, data: roots().slice(1) } }));
    await c.s.setLanguage('en-US');
    await settle();
    assert.equal(c.router.resolve(urlA).name, 'NotFound');
    assert.equal(frameNodes(c.root).length, 0);
    assert.equal(c.router.resolve('/external/Two').name, 'menu:/external/Two');
    c.s.clearSession();
    assert.equal(c.router.getRoutes().length, c.base.length);
    for (const record of c.base) assert.ok(c.router.getRoutes().includes(record), record.path);
    c.s.user.begin('next', c.storage);
    c.s.user.apply(info(), c.storage);
    c.handlers.set('GET /getRouters', () => ({ body: { code: 200, data: [] } }));
    await c.go('/external/Two');
    assert.equal(c.router.currentRoute.value.name, 'NotFound');
    assert.equal(frameNodes(c.root).length, 0);
  } finally { c.dispose(); }
});

test('R14 OPT-24 旧会话迟到的根菜单不能在新会话注册内链', async () => {
  const c = await shell([]);
  try {
    const pending = deferred<Reply>();
    c.handlers.set('GET /getRouters', () => pending.promise);
    const flight = c.s.setLanguage('en-US');
    await settle();
    c.s.clearSession();
    c.s.user.begin('next', c.storage);
    c.s.user.apply(info(), c.storage);
    pending.resolve({ body: { code: 200, data: roots() } });
    await flight;
    assert.equal(c.router.resolve(urlA).name, 'NotFound');
    assert.equal(c.s.menus.entries.length, 0);
  } finally { c.dispose(); }
});

test('R14 OPT-24 同一目录分批挂接，二级ParentView、重复路径与原命名记录均保留', async () => {
  const menus: BackendMenu[] = ['left','right','right'].map(path => ({
    path: '/monitoring', component: 'Layout', children: [
      { path: 'section', component: 'ParentView', children: [{ path, component: post }] },
    ],
  }));
  const c = await shell(menus);
  try {
    for (const path of ['/monitoring','/monitoring/section','/monitoring/section/left','/monitoring/section/right']) {
      assert.equal(c.router.getRoutes().filter(r => r.path === path).length, 1, path);
    }
    assert.deepEqual(c.router.resolve('/monitoring/section/left').matched.map(r => r.path),
      ['/monitoring','/monitoring/section','/monitoring/section/left']);
    c.router.addRoute({ path: '/existing', name: 'menu:/other', component: c.Post });
    const existing = c.router.resolve('/existing').matched[0];
    c.handlers.set('GET /getRouters', () => ({ body: { code: 200, data: [{ path: '/other', component: post }] } }));
    await c.s.setLanguage('en-US');
    assert.ok(c.router.resolve({ name: 'menu:/other' }).matched[0] === existing);
    assert.equal(c.router.resolve('/monitoring/section/left').name, 'NotFound');
    c.s.clearSession();
    assert.ok(c.router.resolve('/existing').matched[0] === existing);
  } finally { c.dispose(); }
});

async function trio(c: Shell) {
  const page = c.page(), field = c.field();
  update(field, '保留这个岗位编码');
  await settle();
  assert.equal(field.props['model-value'], '保留这个岗位编码');
  await c.go(urlA);
  const a = c.frame(srcA);
  await c.go('/external/Two');
  const b = c.frame(srcB);
  for (const frame of [a,b]) (frame.props.onLoad as (e: unknown) => void)({ currentTarget: frame });
  await settle();
  assert.equal(b.parent!.props['aria-busy'], false);
  assert.equal(page.parent?.isDeactivated, true, 'KeepAlive直接包装组件已停用');
  assert.equal(page.isUnmounted, false);
  return { page, field, a, b };
}

test('R14 OPT-25 按钮连续刷新甲只重建甲，乙的加载状态和岗位筛选实例保持', async () => {
  const c = await shell(work(), urlC);
  try {
    const { page, field, a, b } = await trio(c);
    await c.go(urlA);
    let previous = a;
    for (let i = 0; i < 2; i++) {
      await c.refresh();
      const next = c.frame(srcA);
      assert.ok(next !== previous && !all(c.root).includes(previous));
      assert.equal(next.parent!.props['aria-busy'], true);
      assert.ok(c.frame(srcB) === b, '不重建后台乙');
      assert.equal(b.parent!.props['aria-busy'], false);
      assert.equal(c.router.currentRoute.value.fullPath, urlA);
      previous = next;
    }
    await c.go(urlC);
    assert.ok(c.page() === page && c.field() === field);
    assert.equal(field.props['model-value'], '保留这个岗位编码');
    assert.equal(page.parent?.isDeactivated, false);
  } finally { c.dispose(); }
});

test('R14 OPT-25 刷新内链时停用的真实岗位组件不卸载，返回保留筛选与查询', async () => {
  const c = await shell(work(), urlC);
  try {
    const { page, field } = await trio(c);
    await c.command('refresh');
    assert.equal(page.isUnmounted, false);
    await c.go(urlC);
    assert.ok(c.page() === page && c.field() === field);
    assert.equal(c.router.currentRoute.value.fullPath, urlC);
    assert.equal(field.props['model-value'], '保留这个岗位编码');
  } finally { c.dispose(); }
});

test('R14 OPT-25 标签命令刷新岗位时两内链与同组件其他路径不变，关闭后定向释放', async () => {
  const c = await shell(work(), urlC);
  try {
    const { page, a, b } = await trio(c);
    await c.go('/work/other');
    const other = c.page(), otherField = c.field();
    update(otherField, '独立筛选');
    await c.go(urlC);
    assert.ok(c.page() === page);
    await c.command('refresh');
    assert.ok(page.isUnmounted && c.page() !== page);
    assert.equal(c.field().props['model-value'], '');
    assert.equal(c.router.currentRoute.value.fullPath, urlC);
    assert.ok(c.frame(srcA) === a && c.frame(srcB) === b, '保留两内链节点');
    assert.equal(a.parent!.props['aria-busy'], false);
    const fresh = c.page();
    await c.go('/work/other');
    assert.ok(c.page() === other && c.field() === otherField);
    assert.equal(otherField.props['model-value'], '独立筛选');
    await c.command('others');
    assert.ok(fresh.isUnmounted && !other.isUnmounted);
    assert.equal(frameNodes(c.root).length, 0);
    await c.command('close');
    assert.equal(c.router.currentRoute.value.path, '/index');
    assert.ok(other.isUnmounted);
  } finally { c.dispose(); }
});

test('R14 OPT-25 noCache 刷新及离开释放，全部关闭、改密与登出仍清理节点', async () => {
  const c = await shell(work(), urlC);
  try {
    const { page, b } = await trio(c);
    await c.go('/work/once');
    const once = c.page();
    await c.refresh();
    assert.ok(once.isUnmounted && c.page() !== once);
    const second = c.page();
    await c.go('/external/Two');
    assert.ok(second.isUnmounted && c.frame(srcB) === b);
    await c.command('all');
    assert.ok(page.isUnmounted);
    assert.equal(frameNodes(c.root).length, 0);
    await c.go(urlA);
    await c.s.passwordRequired();
    await settle();
    assert.equal(c.router.currentRoute.value.path, '/change-password');
    assert.equal(frameNodes(c.root).length, 0);
    await c.s.logout();
    await settle();
    assert.equal(c.router.resolve(urlA).name, 'NotFound');
    assert.equal(c.s.tags.visited.length, 0);
  } finally { c.dispose(); }
});
