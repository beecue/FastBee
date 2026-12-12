import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h, type Component } from 'vue';
import { RouterView } from 'vue-router';
import { harness, type Handler, type Reply } from './harness';
import { controlledGlobals, mountMemory, type MemoryNode } from './memory-renderer';
import { body, controlledDevice, ControlledMqtt, reply } from './r09-fixture';
import { all, click, component, componentNodes, deferred, press, settle, update } from './r13-fixture';
import { MQTT_FACTORY, MQTT_URL } from '../src/core/iot-mqtt';
import type { BackendMenu } from '../src/types';
import type { Entity } from '../src/types/admin';

const list = '/iot/device', profile = '/user/profile', endpoint = list + '/shortList';
const device = 'iot/device/index', edit = 'iot/device/device-edit', product = 'iot/product/index';
const rights = ['iot:device:list', 'iot:device:add', 'iot:device:query', 'iot:device:edit', 'iot:product:list'];
const oldRow = { ...controlledDevice, deviceName: '站点旧名', locationWay: 1 };
const newRow = { ...oldRow, deviceName: '站点新名', serialNumber: 'SERIALNEW', deviceId: 8 };
const topic = (serial: string) => '/+/' + serial + '/status/post';
const result = (row: Entity) => reply([row], { total: 26 });
const menus = (en = false): BackendMenu[] => [
  { path: '/iot', component: 'Layout', meta: { title: en ? 'Device management' : '设备管理' }, children: [
    { path: 'device', component: device, meta: { title: en ? 'Devices' : '设备列表', noCache: false } },
    { path: 'product', component: product, meta: { title: en ? 'Products' : '产品管理', noCache: false } },
  ] },
];

async function screen(read: Handler, initial = list, source = menus(), permissions = rights) {
  const restore = controlledGlobals();
  const layout = await component('layout/index.vue'), parent = await component('layout/ParentView.vue');
  const views: Record<string, Component> = {};
  for (const name of [device, edit, product]) views[name] = await component('views/' + name + '.vue');
  const f = harness({ token: 'controlled', permissions, roles: ['viewer'], menus: source, views, parent,
    components: { layout, admin: views } });
  const base = f.router.getRoutes();
  f.handlers.set('GET ' + endpoint, read);
  f.handlers.set('GET /iot/product/list', () => reply([]));
  f.handlers.set('GET /iot/device/7', () => reply(oldRow));
  f.handlers.set('GET /iot/model/cache/9', () => reply('{}'));
  f.handlers.set('GET /iot/device/runningStatus', () => reply({ thingsModels: [] }));
  for (const key of ['iot_location_way', 'iot_device_status', 'iot_yes_no', 'iot_product_status', 'iot_device_type']) {
    f.handlers.set('GET /system/dict/data/type/' + key, () => reply([]));
  }
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), f.s);
  const root = m.container, clients: ControlledMqtt[] = [];
  m.app.provide(MQTT_FACTORY, async () => {
    const client = new ControlledMqtt();
    clients.push(client);
    return client;
  }).provide(MQTT_URL, () => 'ws://controlled.invalid/mqtt');
  const requests = () => f.calls.filter(c => c.url === endpoint).map(c => c.params);
  const subscriptions = (history = false) => clients.filter(c => history || !c.closed).flatMap(c => c.subscriptions.flat());
  async function go(path: string) { await f.router.push(path); await settle(); }
  await go(initial);
  const view = m.mount();
  await settle();
  function find(predicate: (n: MemoryNode) => boolean, scope = root) {
    const node = all(scope).find(predicate);
    assert.ok(node, '找不到生产控件 ' + predicate);
    return node;
  }
  function input(key = 'deviceName') {
    const row = find(n => n.props.label === f.s.t('iot.field.' + key));
    return find(n => typeof n.props['onUpdate:modelValue'] === 'function', row);
  }
  const pagination = () => find(n => typeof n.props['onUpdate:currentPage'] === 'function');
  async function secondPage() {
    (pagination().props['onUpdate:currentPage'] as (n: number) => void)(2);
    await settle();
    assert.equal(requests().at(-1).pageNum, 2);
  }
  const button = (key: string) => press(root, f.s.t(key));
  const visible = (title: string) => all(root).some(n => n.text === title);
  const instance = (name = device) => {
    const found = componentNodes(view).find(n => n.component?.type === views[name])?.component;
    assert.ok(found, '页面未挂载 ' + name);
    return found;
  };
  const texts = (scope: MemoryNode) => all(scope).map(n => n.text).filter(Boolean);
  const crumbs = () => texts(find(n => n.props.class === 'breadcrumb-bar'));
  const sidebar = () => texts(find(n => n.props.id === 'sidebar-menu'));
  async function command(name: string) {
    await (find(n => typeof n.props.onCommand === 'function').props.onCommand as (name: string) => Promise<void>)(name);
    await settle();
  }
  function snapshot(label: string) {
    console.log(JSON.stringify({ label, path: f.router.currentRoute.value.fullPath, epoch: f.s.user.epoch,
      reads: requests(), topics: subscriptions(), history: subscriptions(true),
      rows: ['站点旧名', '站点新名', '新增设备', '第二页旧名', '站点改名', '迟到设备'].filter(visible),
      writes: f.calls.filter(c => c.url === list).map(c => [c.method, body(c).deviceName]), crumbs: crumbs(), sidebar: sidebar() }));
  }
  return { ...f, go, root, base, input, button, secondPage, pagination, visible, requests, subscriptions, instance, command,
    snapshot, crumbs, sidebar, dispose() { m.unmount(); restore(); } };
}

for (const mode of ['普通第2页', '带查询和手填筛选', '取消', '保存失败', '保存后点原标签']) {
  test('R16 OPT-29 ' + mode + ' 返回设备列表显示正确行、页码、筛选及订阅', async () => {
    const scoped = mode === '带查询和手填筛选';
    const url = scoped ? list + '?productId=9&groupId=3&sn=SERIAL7#original' : list;
    let row = { ...oldRow, deviceName: '第二页旧名' };
    const c = await screen(config => result(config.params.pageNum === 2 ? { ...row } : newRow), url);
    try {
      c.handlers.set('GET /iot/device/7', () => reply({ ...row }));
      c.handlers.set('PUT ' + list, config => {
        if (mode === '保存失败') return reply(0);
        row = { ...row, deviceName: String(body(config).deviceName) };
        return reply(1);
      });
      const vm = c.instance();
      if (scoped) {
        update(c.input(), '站点');
        await c.button('admin.search');
      }
      await c.secondPage();
      const before = c.requests().length;
      assert.ok(c.visible('第二页旧名'));
      assert.deepEqual(c.subscriptions(), [topic('SERIAL7')]);
      await c.button('admin.details');
      assert.equal(c.router.currentRoute.value.path, list + '-edit');
      assert.equal(c.router.currentRoute.value.query.pageNum, '2');
      assert.equal(c.input().props['model-value'], '第二页旧名');
      update(c.input(), '站点改名');
      if (mode !== '取消') await c.button('app.save');
      assert.equal(c.calls.filter(x => x.method === 'put' && x.url === list).length, mode === '取消' ? 0 : 1);
      assert.equal(c.requests().length, before);
      const saved = !['取消', '保存失败'].includes(mode);
      assert.equal(row.deviceName, saved ? '站点改名' : '第二页旧名');
      if (mode === '保存失败') assert.ok(c.errors.length);
      if (mode === '保存后点原标签') await c.go(c.s.tags.visited.find(tag => tag.path === list)!.fullPath);
      else await c.button('iot.back');
      c.snapshot('编辑-' + mode);
      assert.equal(c.router.currentRoute.value.path, list);
      assert.equal(c.instance().uid, vm.uid);
      assert.equal(c.requests().length, before + Number(saved));
      assert.equal(c.requests().at(-1).pageNum, 2);
      assert.equal(c.pagination().props['current-page'], 2);
      assert.ok(c.visible(row.deviceName));
      assert.equal(c.visible('第二页旧名'), !saved);
      assert.deepEqual(c.subscriptions(), [topic('SERIAL7')]);
      if (scoped) {
        assert.equal(c.input().props['model-value'], '站点');
        const q = c.requests().at(-1);
        assert.deepEqual([q.deviceName, q.productId, q.groupId, q.serialNumber], ['站点', '9', '3', 'SERIAL7']);
      }
      await c.go(profile);
      await c.go(c.s.tags.visited.find(tag => tag.path === list)!.fullPath);
      assert.equal(c.requests().length, before + Number(saved));
    } finally { c.dispose(); }
  });
}

test('R16 OPT-29 新增成功点返回，列表和订阅包含新行', async () => {
  const rows: Entity[] = [oldRow];
  const c = await screen(() => reply([...rows], { total: rows.length + 1 }));
  try {
    c.handlers.set('POST ' + list, config => {
      const added = { ...body(config), deviceId: 8 };
      rows.unshift(added);
      return reply(added);
    });
    await c.button('admin.add');
    const editor = c.instance(edit).exposed as { chooseProduct: (product: Entity) => void };
    editor.chooseProduct({ productId: 9, productName: '产品', deviceType: 1 });
    update(c.input(), '新增设备');
    update(c.input('serialNumber'), 'SERIAL8');
    await c.button('app.save');
    assert.equal(rows.length, 2);
    assert.equal(rows[0]?.deviceName, '新增设备');
    await c.button('iot.back');
    c.snapshot('新增返回');
    assert.equal(c.requests().length, 2);
    assert.ok(c.visible('新增设备') && c.visible('站点旧名'));
    assert.deepEqual(c.subscriptions(), [topic('SERIAL8'), topic('SERIAL7')]);
  } finally { c.dispose(); }
});

for (const filter of [false, true]) for (const late of [false, true]) {
  const scenario = (filter ? '新筛选' : '首次查询') + (late ? '旧响应晚于补读' : '旧响应在返回前完成');
  test('R16 OPT-30 ' + scenario + ' 仅补读一次且不回写旧行或误订阅', async () => {
    const pending = deferred<Reply>(), recovery = deferred<Reply>();
    let count = 0;
    const c = await screen(() => {
      count++;
      if (filter && count === 1) return result(oldRow);
      return count === 1 + Number(filter) ? pending.promise : recovery.promise;
    });
    try {
      const vm = c.instance(), old = result({ ...oldRow, deviceName: '迟到设备' });
      if (filter) {
        assert.ok(c.visible('站点旧名'));
        update(c.input(), '新名');
        await c.button('admin.search');
      }
      const before = 1 + Number(filter);
      assert.equal(count, before);
      await c.go(profile);
      assert.deepEqual(c.subscriptions(), []);
      if (!late) { pending.resolve(old); await settle(); }
      await c.go(list);
      c.snapshot(scenario + '-补读中');
      assert.equal(count, before + 1);
      assert.equal(c.instance().uid, vm.uid);
      assert.equal(c.requests().at(-1).deviceName, filter ? '新名' : undefined);
      assert.deepEqual(c.subscriptions(), []);
      assert.equal(c.visible('站点旧名'), false);
      recovery.resolve(result(newRow));
      await settle();
      assert.ok(c.visible('站点新名'));
      assert.deepEqual(c.subscriptions(), [topic('SERIALNEW')]);
      if (late) { pending.resolve(old); await settle(); }
      c.snapshot(scenario + '-完成');
      assert.equal(c.visible('迟到设备'), false);
      assert.ok(c.visible('站点新名'));
      assert.deepEqual(c.subscriptions(), [topic('SERIALNEW')]);
      assert.deepEqual(c.subscriptions(true), [...(filter ? [topic('SERIAL7')] : []), topic('SERIALNEW')]);
      await c.go(profile);
      await c.go(list);
      assert.equal(count, before + 1);
      assert.ok(c.visible('站点新名'));
    } finally { c.dispose(); }
  });
}

for (const empty of [true, false]) {
  test('R16 OPT-30 成功' + (empty ? '零行' : '非空') + '跨标签不补读，语言和查询各读一次', async () => {
    const c = await screen(() => empty ? reply([]) : result(oldRow));
    try {
      update(c.input(), '站点');
      await c.go(profile);
      await c.go(list);
      assert.equal(c.requests().length, 1);
      assert.equal(c.input().props['model-value'], '站点');
      assert.equal(c.visible('站点旧名'), !empty);
      assert.deepEqual(c.subscriptions(), empty ? [] : [topic('SERIAL7')]);
      await c.s.setLanguage('en-US');
      await settle();
      assert.equal(c.requests().length, 2);
      assert.equal(c.requests()[1].deviceName, '站点');
      await c.go(profile);
      await c.go(list + '?sn=SERIAL7&productId=9');
      c.snapshot(empty ? '有效零行' : '有效非空');
      assert.equal(c.requests().length, 3);
      assert.equal(c.requests()[2].serialNumber, 'SERIAL7');
      assert.equal(c.input().props['model-value'], '');
      assert.equal(c.visible('站点旧名'), !empty);
      assert.deepEqual(c.subscriptions(), empty ? [] : [topic('SERIAL7')]);
    } finally { c.dispose(); }
  });
}

test('R16 OPT-30 补读失败可由页面刷新重试，成功后正常复用', async () => {
  const d = deferred<Reply>();
  let n = 0;
  const c = await screen(() => ++n === 1 ? d.promise : n === 2 ? { status: 503, body: {} } : result(newRow));
  try {
    await c.go(profile);
    d.resolve(result(oldRow));
    await settle();
    await c.go(list);
    c.snapshot('补读失败');
    assert.equal(n, 2);
    assert.deepEqual(c.subscriptions(), []);
    assert.equal(c.visible('站点旧名'), false);
    assert.ok(c.errors.length);
    await c.button('app.refresh');
    assert.equal(n, 3);
    assert.ok(c.visible('站点新名'));
    await c.go(profile);
    await c.go(list);
    assert.equal(n, 3);
    assert.deepEqual(c.subscriptions(), [topic('SERIALNEW')]);
  } finally { c.dispose(); }
});

for (const session of [false, true]) {
  test('R16 OPT-30 ' + (session ? '更换会话' : '关闭标签') + '在途响应不恢复旧行或订阅', async () => {
    const d = deferred<Reply>();
    let n = 0;
    const c = await screen(() => ++n === 1 ? d.promise : result(newRow));
    try {
      const vm = c.instance(), epoch = c.s.user.epoch;
      if (session) {
        await c.s.logout();
        await settle();
        assert.ok(c.s.user.epoch > epoch);
        await c.s.login({ username: 'controlled', password: 'fixture' });
      } else await c.command('all');
      assert.equal(c.s.tags.visited.some(t => t.path === list), false);
      assert.ok(vm.isUnmounted);
      assert.deepEqual(c.subscriptions(), []);
      await c.go(list);
      assert.notEqual(c.instance().uid, vm.uid);
      d.resolve(result(oldRow));
      await settle();
      c.snapshot(session ? '新会话' : '关闭后重开');
      assert.equal(n, 2);
      assert.ok(c.visible('站点新名'));
      assert.equal(c.visible('站点旧名'), false);
      assert.deepEqual(c.subscriptions(true), [topic('SERIALNEW')]);
    } finally { c.dispose(); }
  });
}

test('R16 OPT-31 静态共享目录产品页侧栏与面包屑按实际中英菜单重载', async () => {
  const c = await screen(() => reply([]), '/iot/product', menus(), ['iot:product:list']);
  try {
    const original = c.base.find(r => r.path === '/iot');
    assert.ok(original);
    const meta = { ...original.meta };
    for (const en of [false, true]) {
      if (en) {
        c.handlers.set('GET /getRouters', () => reply(menus(true)));
        await c.s.setLanguage('en-US');
        await settle();
      }
      const labels = en ? ['Device management', 'Products'] : ['设备管理', '产品管理'];
      c.snapshot(en ? '产品英文' : '产品中文');
      for (const label of labels) assert.ok(c.sidebar().includes(label), label);
      assert.deepEqual(c.crumbs(), [c.s.t('app.home'), ...labels]);
      assert.ok(c.router.currentRoute.value.matched[0] === original);
      assert.deepEqual(original.meta, meta);
      assert.equal(c.calls.filter(x => x.url === '/iot/product/list').length, en ? 2 : 1);
    }
    await c.go('/iot/device-edit');
    assert.equal(c.router.currentRoute.value.path, '/401');
    assert.deepEqual(original.meta, meta);
  } finally { c.dispose(); }
});

for (const order of [['a', 'b'], ['b', 'a']]) {
  test('R16 OPT-31 同路径不同标题的两层目录按叶子显示并支持撤权重装 ' + order.join('→'), async () => {
    const source = order.map(key => ({
      path: '/shared', component: 'Layout', meta: { title: '分组' + key }, permissions: ['group:' + key],
      children: [{ path: 'sub', component: 'ParentView', meta: { title: '目录' + key },
        children: [{ path: key, component: product, meta: { title: '产品' + key } }] }],
    }));
    const c = await screen(() => reply([]), '/index', source, ['group:a', 'group:b', 'iot:product:list']);
    try {
      for (const key of [order[1]!, order[0]!]) {
        await c.go('/shared/sub/' + key);
        c.snapshot('分组' + order.join('') + '-' + key);
        const titles = ['分组' + key, '目录' + key, '产品' + key];
        assert.deepEqual(c.crumbs(), [c.s.t('app.home'), ...titles]);
        for (const title of titles) assert.ok(c.sidebar().includes(title), title);
        assert.equal(c.router.currentRoute.value.matched.length, 3);
      }
      await c.go('/index');
      c.s.user.permissions = ['group:b', 'iot:product:list'];
      await c.s.setLanguage('en-US');
      await c.go('/shared/sub/b');
      assert.deepEqual(c.crumbs(), [c.s.t('app.home'), '分组b', '目录b', '产品b']);
      assert.equal(c.router.resolve('/shared/sub/a').name, 'NotFound');
      assert.ok(!c.sidebar().includes('分组a'));
      c.s.clearSession();
      assert.equal(c.router.getRoutes().length, c.base.length);
    } finally { c.dispose(); }
  });
}
