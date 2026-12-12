import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h, type Component, type ComponentInternalInstance } from 'vue';
import { RouterView } from 'vue-router';
import { harness } from './harness';
import { controlledGlobals, mountMemory, type MemoryNode } from './memory-renderer';
import { ControlledMqtt, reply } from './r09-fixture';
import { all, click, component, componentNodes, deferred, frameNodes, settle, update } from './r13-fixture';
import { MQTT_FACTORY, MQTT_URL } from '../src/core/iot-mqtt';
import type { BackendMenu } from '../src/types';

const Root = defineComponent({ setup: () => () => h(RouterView) });
const endpoints = {
  'monitor/operlog/index': '/monitor/operlog/list',
  'monitor/logininfor/index': '/monitor/logininfor/list',
  'system/post/index': '/system/post/list',
  'iot/product/index': '/iot/product/list',
  'iot/device/index': '/iot/device/shortList',
};
type Page = keyof typeof endpoints;
const op = 'monitor/operlog/index', login = 'monitor/logininfor/index', post = 'system/post/index';
const opUrl = '/system/log/operlog?q=1&q=2#filter', loginUrl = '/system/log/logininfor?sort=desc#last';
const postUrl = '/system/post?team=42#filter', frameUrl = '/external/Docs';
const system: BackendMenu[] = [
  { path: '/system', component: 'Layout', meta: { title: '系统管理' }, children: [
    { path: 'log', component: 'ParentView', meta: { title: '日志管理' }, children: [
      { path: 'operlog', component: op, meta: { title: '操作日志', noCache: false } },
      { path: 'logininfor', component: login, meta: { title: '登录日志', noCache: false } },
    ] },
    { path: 'post', component: post, meta: { title: '岗位管理' } },
  ] },
  { path: '/', component: 'Layout', children: [
    { path: 'docs', name: 'Docs', component: 'InnerLink', meta: { link: 'https://controlled.invalid/docs#part' } },
  ] },
];

async function shell(menus: BackendMenu[], permissions = ['*:*:*'], initial = '/index') {
  const restore = controlledGlobals();
  const layout = await component('layout/index.vue'), parent = await component('layout/ParentView.vue');
  const views: Record<string, Component> = {};
  for (const page of Object.keys(endpoints)) views[page] = await component('views/' + page + '.vue');
  for (const edit of ['iot/device/device-edit','iot/product/product-edit']) views[edit] = await component('views/' + edit + '.vue');
  const f = harness({ token: 'controlled', roles: ['viewer'], permissions, menus, parent, views,
    components: { layout, admin: views }, external: await component('layout/InnerLink.vue') });
  for (const endpoint of Object.values(endpoints)) f.handlers.set('GET ' + endpoint, () => reply([]));
  for (const dict of ['sys_oper_type','sys_common_status','iot_device_status','iot_yes_no','iot_product_status','iot_device_type']) {
    f.handlers.set('GET /system/dict/data/type/' + dict, () => reply([]));
  }
  f.s.preferences.topNav = true;
  const base = f.router.getRoutes();
  const m = mountMemory(Root, f.s), root = m.container;
  m.app.provide(MQTT_FACTORY, async () => new ControlledMqtt());
  m.app.provide(MQTT_URL, () => 'ws://controlled.invalid/mqtt');
  const events: string[] = [];
  function observe(vm: ComponentInternalInstance, event: string) {
    const key = Object.keys(endpoints).find(page => views[page] === vm.type);
    if (key) events.push(key + ':' + event + ':' + vm.uid);
  }
  m.app.mixin({
    mounted() { observe(this.$, 'mounted'); },
    activated() { observe(this.$, 'activated'); },
    deactivated() { observe(this.$, 'deactivated'); },
    unmounted() { observe(this.$, 'unmounted'); },
  });
  const requests = (page: Page) => f.calls.filter(call => call.url === endpoints[page]).length;
  const count = (page: Page, event = 'mounted') => events.filter(x => x.startsWith(page + ':' + event + ':')).length;
  async function go(url: string) { await f.router.push(url); await settle(); }
  await go(initial);
  const view = m.mount();
  await settle();
  const instance = (type: Component) => componentNodes(view).find(v => v.component?.type === type)?.component;
  function page(key: Page) {
    const actual = instance(views[key]!);
    assert.ok(actual, '未挂载 ' + key);
    return actual;
  }
  function find(predicate: (n: MemoryNode) => boolean, scope = root) {
    const node = all(scope).find(predicate);
    assert.ok(node, '找不到预期控件 ' + predicate.toString().slice(0,100));
    return node;
  }
  function field(key: string) {
    const row = find(n => n.props.label === f.s.t('fields.' + key));
    return find(n => typeof n.props['onUpdate:modelValue'] === 'function', row);
  }
  async function select(path: string) {
    const top = find(n => n.props.mode === 'horizontal');
    find(n => n.props['data-nav-path'] === path, top);
    (top.props.onSelect as (path: string) => void)(path);
    await settle();
  }
  function side(path: string) {
    return find(n => n.props.index === path && typeof n.props.onClick === 'function', find(n => n.props.id === 'sidebar-menu'));
  }
  async function command(name: string) {
    await (find(n => typeof n.props.onCommand === 'function').props.onCommand as (key: string) => Promise<void>)(name);
    await settle();
  }
  async function closeButton(path: string) {
    const tag = find(n => String(n.props.class).split(' ').includes('tag') &&
      all(n).some(child => child.type === 'a' && String(child.props.href).split(/[?#]/)[0] === path));
    await click(find(n => n.type === 'button', tag));
  }
  function snapshot(label: string) {
    const active = Object.keys(endpoints).filter(key => instance(views[key]!));
    console.log(JSON.stringify({ label, path: f.router.currentRoute.value.fullPath, active, events: [...events],
      lists: f.calls.filter(c => Object.values(endpoints).includes(c.url!)).map(c => c.url), tags: f.s.tags.visited.map(t => t.path) }));
  }
  return { ...f, base, root, parent, go, page, instance, field, requests, count, select, side, closeButton, command, snapshot,
    dispose() { m.unmount(); restore(); } };
}

for (const kind of ['device','product'] as const) {
  const key = ('iot/' + kind + '/index') as Page, path = '/iot/' + kind;
  const menus: BackendMenu[] = [{ path: '/iot', component: 'Layout', redirect: 'noRedirect', meta: { title: '物联网' },
    children: [{ path: kind, component: key, meta: { title: kind, noCache: false } }] }];
  const permission = 'iot:' + kind + ':list';
  test('R15 OPT-26 ' + kind + ' 仅列表角色可经实际顶栏与侧栏发起列表请求，语言重载仍可达', async () => {
    const c = await shell(menus, [permission]);
    try {
      await c.select('/iot');
      await click(c.side(path));
      assert.equal(c.router.currentRoute.value.path, path);
      assert.ok(c.page(key));
      assert.equal(c.requests(key), 1);
      await c.s.setLanguage('en-US');
      await settle();
      assert.equal(c.router.currentRoute.value.path, path);
      assert.ok(c.side(path));
      assert.ok(c.page(key));
      assert.equal(c.requests(key), 2);
      assert.deepEqual(c.s.user.permissions, [permission]);
      c.snapshot(kind + '-language');
    } finally { c.dispose(); }
  });
  test('R15 OPT-26 ' + kind + ' 列表深链与返回保留参数，原两个隐藏编辑入口仍拒绝', async () => {
    const url = path + '?pageNum=2&k=a&k=b#list';
    const c = await shell(menus, [permission], url);
    try {
      assert.equal(c.router.currentRoute.value.fullPath, url);
      assert.equal(c.requests(key), 1);
      await c.go('/index');
      const tag = c.s.tags.visited.find(t => t.path === path);
      assert.equal(tag?.fullPath, url);
      await c.go(tag!.fullPath);
      assert.equal(c.router.currentRoute.value.fullPath, url);
      assert.ok(c.page(key));
      for (const name of ['device','product']) {
        const link = '/iot/' + name + '-edit?id=7#detail', edit = c.router.resolve(link);
        assert.equal(edit.name, name === 'device' ? 'DeviceEdit' : 'ProductEdit');
        assert.deepEqual(edit.meta.permissions, ['iot:device:add']);
        assert.equal(edit.meta.activeMenu, '/iot/' + name + '/list');
        assert.equal(edit.meta.noCache, true);
        assert.equal(edit.fullPath, link);
        await c.go(link);
        assert.equal(c.router.currentRoute.value.path, '/401');
      }
      c.s.clearSession();
      for (const record of c.base) assert.ok(c.router.getRoutes().includes(record), record.path);
      assert.equal(c.router.resolve(path).name, 'NotFound');
    } finally { c.dispose(); }
  });
}

for (const order of [['a','b'],['b','a']]) {
  test('R15 OPT-26 同路径目录按各自父权限双向撤权与重装 ' + order.join('→'), async () => {
    const menus = order.map(key => ({ path: '/shared', component: 'Layout', permissions: ['group:' + key], children: [
      { path: 'logs', component: 'ParentView', roles: ['viewer'], children: [
        { path: key, component: post, permissions: ['read'], meta: { title: key } },
      ] },
    ] }));
    const c = await shell(menus, ['group:a','group:b','read','system:post:list']);
    try {
      for (const key of [order[1]!,order[0]!]) {
        const to = '/shared/logs/' + key, denied = '/shared/logs/' + (key === 'a' ? 'b' : 'a');
        c.s.user.permissions = ['group:' + key,'read','system:post:list'];
        await settle();
        await c.select('/shared');
        assert.equal(all(c.root).some(n => n.props.index === denied), false);
        await click(c.side(to));
        assert.equal(c.router.currentRoute.value.path, to);
        assert.ok(c.page(post));
        await c.go(denied);
        assert.equal(c.router.currentRoute.value.path, '/401');
        await c.go('/index');
      }
      c.s.user.permissions = ['group:a','system:post:list'];
      await c.go('/shared/logs/a');
      assert.equal(c.router.currentRoute.value.path, '/401');
      c.s.user.permissions.push('read');
      await c.s.setLanguage('en-US');
      assert.equal(c.router.resolve('/shared/logs/b').name, 'NotFound');
      assert.equal(c.router.resolve('/shared/logs/a').matched.length, 3);
      c.s.clearSession();
      assert.equal(c.router.getRoutes().length, c.base.length);
    } finally { c.dispose(); }
  });
}

for (const [other, target] of [[loginUrl,login],[postUrl,post],[frameUrl,null]] as const) {
  test('R15 OPT-27 三级操作日志切换到 ' + other + ' 并刷新其他标签，原叶子和请求次数保持', async () => {
    const c = await shell(system, undefined, opUrl);
    try {
      const leaf = c.page(op), filter = c.field('operName');
      assert.ok(c.instance(c.parent), '生产ParentView未挂载');
      assert.deepEqual(c.router.currentRoute.value.matched.map(r => r.path), ['/system','/system/log','/system/log/operlog']);
      const bar = all(c.root).find(n => n.props.class === 'breadcrumb-bar');
      assert.ok(bar);
      for (const label of ['系统管理','日志管理','操作日志']) assert.ok(all(bar).some(n => n.text === label), label);
      update(filter, '原操作人');
      await settle();
      await c.go(other);
      c.snapshot('切换后');
      assert.equal(leaf.isUnmounted, false, '离开时不能销毁三级叶子');
      assert.equal(c.count(op, 'deactivated'), 1);
      if (target) {
        assert.ok(c.page(target));
        assert.equal(c.count(target), 1);
        assert.equal(c.requests(target), 1);
      } else assert.equal(frameNodes(c.root).length, 1);
      await c.command('refresh');
      if (target) {
        assert.equal(c.requests(target), 2);
        assert.equal(c.count(target), 2);
      }
      await c.go(opUrl);
      c.snapshot('返回后');
      assert.ok(c.page(op) === leaf && c.field('operName') === filter, '实际日志实例和控件应保持');
      assert.equal(filter.props['model-value'], '原操作人');
      assert.equal(c.count(op, 'activated'), 2);
      assert.equal(c.count(op), 1);
      assert.equal(c.requests(op), 1);
      assert.equal(c.router.currentRoute.value.fullPath, opUrl);
      assert.deepEqual(c.router.currentRoute.value.query.q, ['1','2']);
    } finally { c.dispose(); }
  });
}

test('R15 OPT-27 仅刷新当前三级叶子，关闭后释放并返回另一日志的原实例', async () => {
  const c = await shell(system, undefined, loginUrl);
  try {
    const prior = c.page(login), field = c.field('userName');
    update(field, '筛选用户');
    await c.go(opUrl);
    const old = c.page(op);
    await c.command('refresh');
    c.snapshot('当前叶子刷新');
    assert.equal(c.count(op), 2);
    assert.equal(c.requests(op), 2);
    assert.equal(c.count(login), 1);
    assert.equal(c.requests(login), 1);
    const fresh = c.page(op);
    assert.ok(old.isUnmounted && fresh !== old, '只销毁旧操作日志');
    await c.command('close');
    assert.equal(fresh.isUnmounted, true);
    assert.equal(c.router.currentRoute.value.fullPath, loginUrl);
    assert.ok(c.page(login) === prior && c.field('userName') === field, '登录日志身份保持');
    assert.equal(field.props['model-value'], '筛选用户');
    assert.equal(c.count(op), 2);
    assert.equal(c.requests(op), 2);
  } finally { c.dispose(); }
});

for (const action of ['button','close','all'] as const) {
  for (const times of [1,2]) {
    test('R15 OPT-28 岗位刷新' + times + '次后' + action + '，延迟导航不重挂或额外读取', async () => {
      const c = await shell(system);
      const gate = deferred<boolean>();
      try {
        await c.go(loginUrl);
        const other = c.page(login);
        await c.go(postUrl);
        for (let i = 0; i < times; i++) await c.command('refresh');
        const current = c.page(post);
        assert.equal(c.requests(post), times + 1);
        assert.equal(c.count(post), times + 1);
        let entered = false;
        const remove = c.router.beforeEach(() => { entered = true; return gate.promise; });
        const closing = action === 'button' ? c.closeButton('/system/post') : c.command(action);
        await settle();
        c.snapshot('离开守卫等待中');
        assert.equal(entered, true);
        assert.equal(c.router.currentRoute.value.fullPath, postUrl);
        const mountedDuring = c.count(post), readsDuring = c.requests(post);
        const retained = c.page(post) === current && !other.isUnmounted;
        gate.resolve(true);
        await closing;
        await settle();
        remove();
        c.snapshot('导航结束');
        assert.equal(mountedDuring, times + 1);
        assert.equal(readsDuring, times + 1);
        assert.equal(retained, true);
        assert.equal(c.count(post), times + 1);
        assert.equal(c.count(post, 'unmounted'), times + 1);
        assert.equal(c.requests(post), times + 1);
        assert.equal(current.isUnmounted, true);
        assert.equal(c.s.tags.visited.some(t => t.path === '/system/post'), false);
        assert.equal(c.s.tags.visited.some(t => t.path === '/index' && t.affix), true);
        if (action === 'all') {
          assert.equal(c.router.currentRoute.value.path, '/index');
          assert.equal(other.isUnmounted, true);
          assert.deepEqual(c.s.tags.visited.map(t => t.path), ['/index']);
        } else {
          assert.equal(c.router.currentRoute.value.fullPath, loginUrl);
          assert.ok(c.page(login) === other, '保留其他标签实例');
        }
      } finally { gate.resolve(false); c.dispose(); }
    });
  }
}

for (const action of ['close','all']) {
  test('R15 OPT-28 导航取消时' + action + '保留实际标签、版本、筛选和当前实例', async () => {
    const c = await shell(system, undefined, postUrl);
    try {
      await c.command('refresh');
      const current = c.page(post), field = c.field('postCode');
      update(field, '原岗位编码');
      await settle();
      const before = JSON.stringify(c.s.tags.visited);
      const remove = c.router.beforeEach(() => false);
      await c.command(action);
      remove();
      c.snapshot('取消导航');
      assert.equal(c.router.currentRoute.value.fullPath, postUrl);
      assert.equal(c.requests(post), 2);
      assert.equal(c.count(post), 2);
      assert.equal(JSON.stringify(c.s.tags.visited), before);
      assert.ok(c.page(post) === current && !current.isUnmounted, '取消后仍是原实例');
      assert.equal(field.props['model-value'], '原岗位编码');
      update(field, '取消后可继续输入');
      await settle();
      assert.equal(field.props['model-value'], '取消后可继续输入');
      await c.command(action);
      assert.equal(c.router.currentRoute.value.path, '/index');
      assert.equal(c.requests(post), 2);
    } finally { c.dispose(); }
  });
}
