import { test } from 'node:test';
import assert from 'node:assert/strict';
import { CanceledError } from 'axios';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { harness, type Handler, type Reply } from './harness';
import { controlledGlobals, mountMemory, type MemoryNode } from './memory-renderer';
import { body, buttons, controlledDevice, ControlledMqtt, reply } from './r09-fixture';
import { all, button, click, component, componentNodes, deferred, press, settle, update } from './r13-fixture';
import { MQTT_FACTORY, MQTT_URL } from '../src/core/iot-mqtt';
import type { Entity } from '../src/types/admin';

const list = '/iot/device', edit = list + '-edit', product = '/iot/product', profile = '/user/profile';
const deviceView = 'iot/device/index', editView = 'iot/device/device-edit', productView = 'iot/product/index';
const oldRow: Entity = { ...controlledDevice, locationWay: 1, deviceName: '站点原名' };
const other = { ...oldRow, deviceId: 8, serialNumber: 'SERIAL8', deviceName: '乙设备', productId: 10 };
const pageOne = { ...oldRow, deviceId: 11, serialNumber: 'SERIAL11', deviceName: '站点首页' };
const topics = (...serials: string[]) => serials.map(serial => '/+/' + serial + '/status/post');
const page = (...rows: Entity[]) => reply(rows, { total: 26 });

async function mountList(read: Handler, initial: string) {
  const restore = controlledGlobals();
  const layout = await component('layout/index.vue');
  const views = {
    [deviceView]: await component('views/' + deviceView + '.vue'),
    [editView]: await component('views/' + editView + '.vue'),
    [productView]: await component('views/' + productView + '.vue'),
  };
  const f = harness({
    token: 'controlled', roles: ['viewer'], views, components: { layout, admin: views },
    permissions: ['iot:device:list', 'iot:device:query', 'iot:device:add', 'iot:device:edit', 'iot:product:list'],
    menus: [{ path: '/iot', component: 'Layout', meta: { title: '设备管理' }, children: [
      { path: 'device', component: deviceView, meta: { title: '设备列表', noCache: false } },
      { path: 'product', component: productView, meta: { title: '产品管理', noCache: false } },
    ] }],
  });
  const success: string[] = [], clients: ControlledMqtt[] = [];
  f.s.ui.success = message => success.push(message);
  f.handlers.set('GET ' + list + '/shortList', read);
  f.handlers.set('GET ' + product + '/list', () => reply([{ productId: 10, productName: '产品乙', status: 2 }]));
  for (const row of [oldRow, other]) {
    f.handlers.set('GET ' + list + '/' + row.deviceId, () => reply({ ...row }));
    f.handlers.set('GET /iot/model/cache/' + row.productId, () => reply('{}'));
  }
  f.handlers.set('GET ' + list + '/runningStatus', () => reply({ thingsModels: [] }));
  for (const key of ['iot_location_way', 'iot_device_status', 'iot_yes_no', 'iot_product_status', 'iot_device_type']) {
    f.handlers.set('GET /system/dict/data/type/' + key, () => reply([]));
  }
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), f.s);
  m.app.provide(MQTT_FACTORY, async () => {
    const client = new ControlledMqtt();
    clients.push(client);
    return client;
  }).provide(MQTT_URL, () => 'ws://controlled.invalid/mqtt');
  const root = m.container;
  const go = async (url: string) => { await f.router.push(url); await settle(); };
  await go(initial);
  const view = m.mount();
  await settle();
  const current = () => f.router.currentRoute.value;
  const reads = () => f.calls.filter(c => c.url === list + '/shortList').map(c => c.params);
  const writes = () => f.calls.filter(c => c.url === list && ['put','post'].includes(c.method ?? ''));
  const active = () => clients.filter(c => !c.closed).flatMap(c => c.subscriptions.flat());
  const visible = (name: string, scope = root) => all(scope).some(n => n.text === name);
  const cards = () => all(root).filter(n => n.type === 'article');
  const action = (key: string) => press(root, f.s.t(key));
  function find(predicate: (n: MemoryNode) => boolean, scope = root) {
    const node = all(scope).find(predicate);
    assert.ok(node, '缺少实际控件 ' + predicate);
    return node;
  }
  function input(key = 'deviceName') {
    const group = find(n => n.props.label === f.s.t('iot.field.' + key));
    return find(n => typeof n.props['onUpdate:modelValue'] === 'function', group);
  }
  function instance(key: keyof typeof views = deviceView) {
    const vm = componentNodes(view).find(n => n.component?.type === views[key])?.component;
    assert.ok(vm, '未挂载 ' + key);
    return vm;
  }
  async function listTag() {
    const nav = find(n => n.type === 'nav' && n.props.class === 'tags');
    const link = find(n => n.type === 'a' && String(n.props.href).split(/[?#]/)[0] === list, nav);
    await (link.props.onClick as (event: object) => Promise<void>)({ button: 0, preventDefault() {} });
    await settle();
  }
  function record(label: string) {
    const names = ['站点原名', '站点改名', '站点新增', '乙设备', '甲迟到'];
    console.log(JSON.stringify({ label, path: current().fullPath, epoch: f.s.user.epoch, reads: reads(),
      writes: writes().map(c => [c.method, body(c).deviceName]), rows: names.filter(n => visible(n)),
      cards: names.filter(n => cards().some(card => visible(n, card))),
      details: buttons(root, f.s.t('admin.details')).length, topics: active(), errors: f.errors.length, success: success.length,
      instances: componentNodes(view).filter(n => Object.values(views).includes(n.component!.type)).map(n => n.component!.uid) }));
  }
  return { ...f, root, success, reads, writes, go, active, visible, cards, action, input, find, instance, listTag, current, record,
    dispose() { m.unmount(); restore(); } };
}

type Outcome = '成功' | '业务失败' | '写入零行' | '取消' | '换会话' | '撤写权限' | '撤列表权限' | '覆盖在途读取' | '再次进入编辑页';
type Exit = '页面返回' | '原标签' | '其他页';
async function delayedSave(add: boolean, exit: Exit, outcome: Outcome) {
  const label = [add ? 'POST' : 'PUT', exit, outcome].join('-');
  const url = list + '?productId=9&groupId=3#filtered';
  const sent = deferred<void>(), commit = deferred<void>(), stale = deferred<Reply>();
  let saved = false, delayNextRead = false;
  const c = await mountList(config => {
    if (delayNextRead) { delayNextRead = false; return stale.promise; }
    if (add) return saved ? page({ ...oldRow, deviceId: 12, serialNumber: 'SERIAL12', deviceName: '站点新增' }, oldRow) : page(oldRow);
    if (config.params.pageNum === 1) return page(pageOne);
    return page(saved ? { ...oldRow, deviceName: '站点改名' } : oldRow);
  }, url);
  try {
    c.handlers.set((add ? 'POST ' : 'PUT ') + list, async config => {
      sent.resolve();
      await commit.promise;
      if (outcome === '业务失败') return { body: { code: 500, msg: '旧编辑请求失败' } };
      if (outcome === '写入零行') return reply(0);
      if (outcome === '取消') throw new CanceledError('受控取消');
      saved = true;
      return reply(add ? { ...body(config), deviceId: 12 } : 1);
    });
    const vm = c.instance();
    update(c.input(), '站点');
    await c.action('admin.search');
    if (!add) {
      const pager = c.find(n => typeof n.props['onUpdate:currentPage'] === 'function');
      (pager.props['onUpdate:currentPage'] as (page: number) => void)(2);
      await settle();
    }
    assert.ok(c.visible('站点原名'));
    const count = c.reads().length;
    await c.action(add ? 'admin.add' : 'admin.details');
    assert.equal(c.current().path, edit);
    const oldEditor = c.instance(editView);
    const exposed = oldEditor.exposed as { chooseProduct: (p: Entity) => void; form: { value: Entity } };
    if (add) {
      exposed.chooseProduct({ productId: 9, productName: '测试产品', deviceType: 1 });
      update(c.input('serialNumber'), 'SERIAL12');
    }
    const title = add ? '站点新增' : '站点改名';
    update(c.input(), title);
    const form = JSON.stringify(exposed.form.value);
    const saving = c.action('app.save');
    await sent.promise;
    await settle();
    assert.equal(c.writes().length, 1);
    assert.equal(body(c.writes()[0]).deviceName, title);
    assert.equal(saved, false);
    if (exit === '页面返回') await c.action('iot.back');
    else if (exit === '原标签') await c.listTag();
    else await c.go(profile);
    assert.ok(oldEditor.isUnmounted);
    assert.equal(c.current().path, exit === '其他页' ? profile : list);
    assert.equal(c.reads().length, count);
    assert.deepEqual(c.active(), exit === '其他页' ? [] : topics('SERIAL7'));
    let pendingRead: Promise<void> | undefined;
    if (outcome === '换会话') {
      await c.s.logout();
      await c.s.login({ username: 'controlled', password: 'fixture' });
      await c.go(url);
      assert.notEqual(c.instance().uid, vm.uid);
    } else if (outcome === '撤写权限' || outcome === '撤列表权限') {
      const denied = outcome === '撤列表权限' ? 'iot:device:list' : add ? 'iot:device:add' : 'iot:device:edit';
      c.s.user.permissions = c.s.user.permissions.filter(p => p !== denied);
      await settle();
    } else if (outcome === '覆盖在途读取') {
      delayNextRead = true;
      pendingRead = c.action('app.refresh');
      await settle();
      assert.equal(c.reads().length, count + 1);
    } else if (outcome === '再次进入编辑页') {
      await c.action('admin.add');
      update(c.input(), '新编辑草稿');
      await settle();
      assert.notEqual(c.instance(editView).uid, oldEditor.uid);
    }
    const before = c.reads().length, beforeTopics = c.active();
    const details = () => c.calls.filter(x => x.url === list + '/runningStatus').length;
    const prepared = details();
    c.record(label + '-响应前');
    commit.resolve();
    await saving;
    await settle();
    c.record(label + '-响应后');
    assert.equal(c.writes().length, 1);
    assert.equal(details(), prepared);
    assert.equal(JSON.stringify(exposed.form.value), form);
    assert.deepEqual(c.success, []);
    assert.deepEqual(c.errors, []);
    if (!['成功', '覆盖在途读取', '再次进入编辑页'].includes(outcome)) {
      assert.equal(c.reads().length, before);
      assert.deepEqual(c.active(), beforeTopics);
      assert.equal(c.visible(title), false);
      return;
    }
    if (exit === '其他页' || outcome === '再次进入编辑页') {
      assert.equal(c.reads().length, before);
      if (outcome === '再次进入编辑页') assert.equal(c.input().props['model-value'], '新编辑草稿');
      await c.listTag();
    }
    if (pendingRead) {
      stale.resolve(page(oldRow));
      await pendingRead;
      await settle();
    }
    c.record(label + '-收敛');
    assert.equal(c.instance().uid, vm.uid);
    assert.equal(c.reads().length, before + 1);
    const q = c.reads().at(-1);
    assert.deepEqual([q.pageNum, q.productId, q.groupId, q.deviceName], [add ? 1 : 2, '9', '3', '站点']);
    assert.equal(c.input().props['model-value'], '站点');
    assert.ok(c.visible(title));
    assert.equal(c.visible('站点原名'), add);
    assert.deepEqual(c.active(), add ? topics('SERIAL12', 'SERIAL7') : topics('SERIAL7'));
    await c.go(profile);
    await c.listTag();
    assert.equal(c.reads().length, before + 1);
    assert.ok(c.visible(title));
  } finally {
    commit.resolve();
    stale.resolve(page(oldRow));
    c.dispose();
  }
}

for (const add of [false, true]) {
  for (const exit of ['页面返回', '原标签', '其他页'] as const) {
    test('R17 OPT-32 ' + (add ? '新增' : '改名') + '请求已发出，先离开至' + exit + '再成功，列表仅更新一次',
      () => delayedSave(add, exit, '成功'));
  }
  for (const outcome of ['业务失败', '取消', '换会话', '撤写权限', '撤列表权限'] as const) {
    test('R17 OPT-32 ' + (add ? '新增' : '修改') + '先返回后' + outcome + '，旧请求不影响当前页',
      () => delayedSave(add, '页面返回', outcome));
  }
}
for (const outcome of ['写入零行', '覆盖在途读取', '再次进入编辑页'] as const) {
  test('R17 OPT-32 改名返回后' + outcome + '，列表与表单保持正确归属', () => delayedSave(false, '原标签', outcome));
}

for (const mode of ['正常切换', '甲在乙等待时迟到', '甲在乙完成后迟到', '乙失败重试', '乙成功零行']) {
  test('R17 OPT-33 产品甲切至乙，' + mode + '时行、卡片操作和订阅一致', async () => {
    const old = deferred<Reply>(), next = deferred<Reply>();
    const interrupted = mode.startsWith('甲在');
    let a = 0, b = 0;
    const c = await mountList(config => {
      if (config.params.productId === '9') return ++a === 1 ? page(oldRow) : old.promise;
      if (config.params.productId === '10') return ++b === 1 ? next.promise : page(other);
      throw Error('意外的产品查询');
    }, list + '?productId=9&t=1');
    try {
      const vm = c.instance();
      await c.action('iot.changeView');
      assert.equal(c.cards().length, 1);
      assert.ok(c.visible('站点原名', c.cards()[0]!));
      assert.deepEqual(c.active(), topics('SERIAL7'));
      if (interrupted) {
        update(c.input(), '甲筛选');
        await c.action('admin.search');
        assert.equal(a, 2);
      }
      await c.go(product);
      assert.deepEqual(c.active(), []);
      assert.ok(c.visible('产品乙'));
      await c.action('iot.devices');
      const url = c.current().fullPath;
      assert.equal(c.current().path, list);
      assert.equal(c.current().query.productId, '10');
      assert.ok(Number(c.current().query.t) > 1);
      assert.equal(c.instance().uid, vm.uid);
      assert.equal(c.input().props['model-value'], '');
      assert.equal(c.reads().at(-1).productId, '10');
      assert.equal(b, 1);
      if (mode === '甲在乙等待时迟到') {
        old.resolve(page({ ...oldRow, deviceName: '甲迟到' }));
        await settle();
      }
      c.record(mode + '-等待');
      assert.deepEqual(c.active(), []);
      assert.equal(c.cards().length, 0);
      assert.equal(c.visible('站点原名'), false);
      assert.equal(c.visible('甲迟到'), false);
      assert.equal(buttons(c.root, c.s.t('admin.details')).length, 0);
      assert.equal(buttons(c.root, c.s.t('iot.running')).length, 0);
      assert.equal(c.calls.some(x => x.url === list + '/7'), false);
      const empty = mode === '乙成功零行', retry = mode === '乙失败重试';
      next.resolve(retry ? { status: 503, body: {} } : empty ? reply([]) : page(other));
      await settle();
      if (retry) {
        assert.ok(c.errors.length);
        assert.equal(c.cards().length, 0);
        assert.deepEqual(c.active(), []);
        await c.action('app.refresh');
      }
      if (mode === '甲在乙完成后迟到') {
        old.resolve(page({ ...oldRow, deviceName: '甲迟到' }));
        await settle();
      }
      c.record(mode + '-完成');
      assert.equal(c.visible('甲迟到'), false);
      assert.equal(c.visible('站点原名'), false);
      assert.equal(c.visible('乙设备'), !empty);
      assert.equal(c.cards().length, empty ? 0 : 1);
      assert.deepEqual(c.active(), empty ? [] : topics('SERIAL8'));
      assert.equal(b, retry ? 2 : 1);
      await c.go(profile);
      await c.listTag();
      assert.equal(c.current().fullPath, url);
      assert.equal(a, interrupted ? 2 : 1);
      assert.equal(b, retry ? 2 : 1);
      assert.deepEqual(c.active(), empty ? [] : topics('SERIAL8'));
      if (!empty) {
        const card = c.cards()[0]!;
        assert.ok(c.visible('乙设备', card));
        await click(button(card, c.s.t('admin.details')));
        assert.equal(c.current().path, edit);
        assert.equal(c.current().query.deviceId, '8');
        assert.equal(c.calls.filter(x => x.url === list + '/8').length, 1);
        assert.equal(c.calls.some(x => x.url === list + '/7'), false);
      }
    } finally {
      old.resolve(page(oldRow));
      next.resolve(page(other));
      c.dispose();
    }
  });
}
