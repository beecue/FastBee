import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { harness } from './harness';
import { controlledGlobals, mountMemory, type MemoryNode } from './memory-renderer';
import { all, click, component, settle } from './r13-fixture';
import { allowedRoute } from '../src/core/navigation';
import type { BackendMenu } from '../src/types';

const Root = defineComponent({ setup: () => () => h(RouterView) });
const Page = defineComponent({ setup: () => () => h('div', 'loaded') });
const source: BackendMenu[] = [
  { path: '/iot-platform', component: 'Layout', meta: { title: '物联网' }, children: [
    { path: 'iot', component: 'ParentView', meta: { title: '设备管理' }, children: [
      { path: 'device', component: 'iot/device/index', meta: { title: '设备列表' } },
    ] },
    { path: 'system', component: 'ParentView', meta: { title: '系统管理' }, children: [
      { path: 'log', component: 'ParentView', meta: { title: '日志管理' }, children: [
        { path: 'operlog', component: 'fixture/index', meta: { title: '操作日志' } },
      ] },
    ] },
  ] },
  { path: '/ai', component: 'Layout', meta: { title: '人工智能' }, children: [
    { path: 'chat', component: 'ai/chat/index', meta: { title: '物联网助手' } },
    { path: 'modelService', component: 'ai/modelService/index', meta: { title: '模型管理' } },
  ] },
  { path: '/video', component: 'Layout', meta: { title: '视频中心' }, children: [
    { path: 'sip', component: 'fixture/index', meta: { title: '通道管理' }, query: '{"tab":"channels"}' },
  ] },
  { path: '/screen', component: 'Layout', meta: { title: '数据可视化' }, children: [
    { path: 'https://controlled.invalid/bigScreen', component: 'ParentView', meta: { title: '大屏展示' } },
  ] },
];

async function render(menus: BackendMenu[], path: string, permissions: string[], mobile = false) {
  const restore = controlledGlobals();
  if (mobile) window.innerWidth = 390;
  const views = { 'iot/device/index': Page, 'iot/device/device-edit': Page, 'ai/chat/index': Page, 'ai/modelService/index': Page };
  const f = harness({ token: 'controlled', roles: ['viewer'], menus, permissions, views,
    components: { layout: await component('layout/index.vue'), admin: views },
    parent: await component('layout/ParentView.vue') });
  f.s.preferences.topNav = false;
  await f.router.push(path);
  const m = mountMemory(Root, f.s);
  m.mount();
  await settle();
  const nodes = () => all(m.container);
  const top = () => nodes().filter(n => n.props['data-nav-path']);
  const active = () => top().find(n => n.props['aria-current'])?.props['data-nav-path'];
  const side = () => all(nodes().find(n => n.props.id === 'sidebar-menu')!);
  const indexes = () => side().map(n => n.props.index).filter(Boolean);
  const select = (key: string) => click(top().find(n => n.props['data-nav-path'] === key)!);
  return { f, m, top, active, side, indexes, select, dispose() { m.unmount(); restore(); } };
}

test('模块导航按后台顺序分组，保留原页面地址、查询参数和外链', async () => {
  const c = await render(source, '/index', ['ai:chat:add']);
  try {
    assert.deepEqual(c.top().map(n => n.props.title), ['物联网', '人工智能', '视频中心', '数据可视化']);
    assert.equal(c.active(), '/iot-platform');
    assert.ok(c.indexes().includes('/iot/device'));
    assert.ok(c.indexes().includes('/system/log/operlog'));
    assert.ok(!c.indexes().includes('/ai/chat'));
    await c.select('/ai');
    assert.equal(c.f.router.currentRoute.value.path, '/ai/chat');
    assert.equal(c.active(), '/ai');
    assert.deepEqual(c.indexes(), ['/ai/chat']);
    await c.select('/video');
    assert.equal(c.f.router.currentRoute.value.fullPath, '/video/sip?tab=channels');
    assert.equal(c.active(), '/video');
    await c.select('/screen');
    assert.equal(c.active(), '/screen');
    assert.equal(c.f.router.currentRoute.value.path, '/video/sip');
    assert.ok(c.side().some(n => n.props.href === 'https://controlled.invalid/bigScreen' && n.props.rel === 'noopener noreferrer'));
    await c.select('/iot-platform');
    assert.equal(c.f.router.currentRoute.value.path, '/index');
    assert.equal(c.active(), '/iot-platform');
    await c.f.router.push('/system/log/operlog');
    await settle();
    assert.equal(c.active(), '/iot-platform');
    assert.equal(c.f.router.currentRoute.value.matched.length, 4);
  } finally { c.dispose(); }
});

test('顶部和侧栏各层按数值升序显示，同值保留后台次序，切换模块进入排序后的首个可用页', async () => {
  const menus = structuredClone(source);
  const [iot, ai, video, screen] = menus;
  iot!.orderNum = 10;
  ai!.orderNum = '2';
  video!.orderNum = 0;
  screen!.orderNum = 2;
  const [devices, system] = iot!.children!;
  devices!.orderNum = 9;
  system!.orderNum = 3;
  devices!.children![0]!.orderNum = 10;
  devices!.children!.push(
    { path: 'hidden', component: 'fixture/index', hidden: true, orderNum: 0 },
    { path: 'denied', component: 'fixture/index', permissions: ['denied'], orderNum: 1 },
    { path: 'product', component: 'fixture/index', orderNum: '2' },
  );
  ai!.children![0]!.orderNum = 20;
  ai!.children![1]!.orderNum = 1;
  const original = structuredClone(menus);
  const c = await render(menus, '/index', ['ai:chat:add', 'ai:model:list']);
  try {
    assert.deepEqual(c.top().map(n => n.props.title), ['视频中心', '人工智能', '数据可视化', '物联网']);
    assert.equal(c.active(), '/iot-platform');
    assert.deepEqual(c.indexes(), ['/index', '/system', '/system/log', '/system/log/operlog', '/iot', '/iot/product', '/iot/device']);
    await c.select('/ai');
    assert.deepEqual(c.indexes(), ['/ai/modelService', '/ai/chat']);
    assert.equal(c.f.router.currentRoute.value.path, '/ai/modelService');
    assert.deepEqual(menus, original);
  } finally { c.dispose(); }
});

test('保存后刷新导航，先前迟到的响应或失败的刷新不能覆盖新顺序', async () => {
  const c = await render(source, '/index', ['ai:chat:add']);
  try {
    const { s, handlers } = c.f;
    let finish!: () => void;
    const delayed = new Promise<void>(resolve => { finish = resolve; });
    handlers.set('GET /getRouters', async () => {
      await delayed;
      return { body: { code: 200, data: source } };
    });
    const stale = s.refreshMenus();
    await settle();
    const updated = source.map((item, i) => ({ ...item, orderNum: source.length - i }));
    handlers.set('GET /getRouters', () => ({ body: { code: 200, data: updated } }));
    await s.refreshMenus();
    finish();
    await stale;
    handlers.set('GET /getRouters', () => ({ body: { code: 500, msg: 'error' } }));
    await s.refreshMenus();
    await settle();
    assert.deepEqual(c.top().map(n => n.props.title), ['数据可视化', '视频中心', '人工智能', '物联网']);
    assert.equal(c.active(), '/iot-platform');
  } finally { c.dispose(); }
});

test('直达与隐藏编辑页沿用原 IoT 布局，目录授权链在撤权后仍生效', async () => {
  const menus = structuredClone(source);
  menus[0]!.permissions = ['group:view'];
  const c = await render(menus, '/iot/device', ['group:view', 'iot:device:add']);
  try {
    assert.equal(c.active(), '/iot-platform');
    assert.equal(c.top().some(n => n.props.title === '人工智能'), false);
    const crumbs = all(c.m.container).find(n => String(n.props.class).includes('breadcrumb-bar'));
    assert.ok(crumbs && JSON.stringify(crumbs, (key, value) => key === 'parent' ? undefined : value).includes('物联网'));
    assert.equal(allowedRoute(c.f.router.resolve('/iot/device'), ['viewer'], []), false);
    await c.f.router.push('/iot/device-edit');
    await settle();
    assert.equal(c.active(), '/iot-platform');
    assert.ok(c.side().some(n => n.props['default-active'] === '/iot/device'));
    c.f.s.user.permissions = [];
    await settle();
    assert.ok(!c.top().some(n => n.props.title === '物联网'));
    assert.ok(!c.indexes().includes('/iot/device'));
  } finally { c.dispose(); }
});

test('只获独立模块权限的移动端账号看不到空目录，外链组打开侧栏', async () => {
  const c = await render([source[1]!, { ...source[2]!, children: [] }, source[3]!], '/index', ['ai:model:list'], true);
  try {
    assert.deepEqual(c.top().map(n => n.props.title), ['人工智能', '数据可视化']);
    await c.select('/ai');
    assert.equal(c.f.router.currentRoute.value.path, '/ai/modelService');
    assert.deepEqual(c.indexes(), ['/ai/modelService']);
    await c.select('/screen');
    assert.equal(c.active(), '/screen');
    assert.ok(all(c.m.container).some((n: MemoryNode) => String(n.props.class).includes('mobile-open')));
  } finally { c.dispose(); }
});

test('分组导航保留独立标签偏好，撤回对话权限后移除快捷入口', async () => {
  const c = await render(source, '/index', ['ai:chat:add']);
  try {
    const hasShortcut = () => all(c.m.container).some(node => String(node.props.class).includes('assistant-link'));
    const hasTags = () => all(c.m.container).some(node => node.props.class === 'tags');
    assert.equal(hasShortcut(), true);
    assert.equal(hasTags(), false);
    assert.equal(c.f.s.preferences.showTags, true);
    c.f.s.preferences.moduleTags = true;
    await settle();
    assert.equal(hasTags(), true);
    const stored = harness({ storage: c.f.storage, guarded: false });
    assert.equal(stored.s.preferences.moduleTags, true);
    c.f.s.user.permissions = [];
    await settle();
    assert.equal(hasShortcut(), false);
    assert.equal(c.top().some(node => node.props['data-nav-path'] === '/ai'), false);
  } finally { c.dispose(); }
});

test('顶栏助手在业务页独立打开和收起，撤权卸载已打开的面板', async () => {
  const c = await render(source, '/index', ['ai:chat:add']);
  try {
    const nodes = () => all(c.m.container);
    const shortcut = () => nodes().find(n => n.props.class === 'assistant-link')!;
    const panel = () => nodes().find(n => n.props.id === 'ai-copilot');
    assert.equal(panel(), undefined);
    await click(shortcut());
    assert.equal(c.f.router.currentRoute.value.path, '/index');
    assert.equal(shortcut().props['aria-expanded'], true);
    assert.ok(panel());
    assert.ok(!c.f.calls.some(call => call.url?.includes('/ai/chatRecord')));
    await click(shortcut());
    assert.equal(shortcut().props['aria-expanded'], false);
    assert.equal(panel()?.style.display, 'none');
    await click(shortcut());
    c.f.s.user.permissions = [];
    await settle();
    assert.equal(panel(), undefined);
    assert.equal(shortcut(), undefined);
    assert.equal(c.f.router.currentRoute.value.path, '/index');
  } finally { c.dispose(); }
});
