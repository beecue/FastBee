import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h, KeepAlive, reactive, ref } from 'vue';
import { RouterView } from 'vue-router';
import { harness, info, type Handler, type Reply } from './harness';
import { controlledGlobals, mountMemory, textOf, compileClient, type MemoryNode } from './memory-renderer';
import { controlledDevice, ControlledMqtt, reply } from './r09-fixture';
import { all, click, component, deferred, press, settle } from './r13-fixture';
import { MQTT_FACTORY, MQTT_URL } from '../src/core/iot-mqtt';
import type { Entity } from '../src/types/admin';
import { preferenceReplies, preferencesPath } from './r27-preferences';

test('R18-01 固定大屏精确命中独立隐藏路由，保留直达查询，不新增菜单和标签', async () => {
  const f = harness({ token: 'screen' });
  await f.router.push('/index');
  const tags = [...f.s.tags.visited], menus = [...f.s.menus.entries];
  await f.router.push('/bigScreen?view=1');
  const route = f.router.currentRoute.value;
  console.log('R18-01', route.name, route.fullPath, route.matched.length, route.meta);
  assert.equal(route.name, 'BigScreen');
  assert.equal(route.fullPath, '/bigScreen?view=1');
  assert.equal(route.meta.hidden, true);
  assert.equal(route.meta.noTag, true);
  assert.equal(route.matched.length, 1);
  assert.equal(f.router.resolve('/bigscreen').name, 'NotFound');
  assert.deepEqual(f.s.tags.visited, tags);
  assert.deepEqual(f.s.menus.entries, menus);
});

test('R18-02 未登录和强制改密均保留大屏回跳且不读取业务数据', async () => {
  for (const token of ['', 'locked']) {
    const f = harness({ token, needChangePwd: true });
    await f.router.push('/bigScreen?view=1');
    assert.equal(f.router.currentRoute.value.path, token ? '/change-password' : '/login');
    assert.equal(f.router.currentRoute.value.query.redirect, '/bigScreen?view=1');
    assert.deepEqual(f.calls.map(c => c.url), token ? ['/getInfo'] : []);
  }
});

const urls = {
  overview: '/iot/device/statistic', stats: '/bashBoard/stats', monitor: '/iot/deviceLog/list',
  map: '/iot/device/all', server: '/monitor/server', metrics: '/bashBoard/metrics', alerts: '/iot/log/list',
};
type Source = keyof typeof urls;
const point = { ...controlledDevice, longitude: '0', latitude: 0, networkAddress: '甲站', activeTime: '2026-01-01 11:22:33', firmwareVersion: '3.1' };
const logs = Array.from({ length: 6 }, (_, i) => ({
  serialNumber: 'LOG' + i, identify: 'temperature' + i, logType: i + 1, logValue: i ? '23.7' : '0', createTime: '2026-08-07 12:34:56',
}));
const alerts = Array.from({ length: 5 }, (_, i) => ({
  serialNumber: 'FUN' + i, identify: 'speed' + i, resultCode: i, funValue: 'rpm' + (708 + i), createTime: '2026-08-07 23:34:56',
}));
const stats = { connection_count: 0, session_count: 2, subscription_count: 3, retain_count: 4,
  connection_total: 17, session_total: 19, subscription_total: 23, retain_total: 29 };
const metrics = { today_received: 0, today_send: 4, subscribe_total: 22, send_total: 69, receive_total: 81, auth_total: 92, connect_total: 107 };
const samples = {
  monitor: logs, alerts, stats, metrics, map: [point],
  overview: { deviceCount: 29, deviceOnlineCount: 7, alertCount: 0 },
  server: { sys: { computerName: 'srv-01', computerIp: '192.0.2.1', osName: 'Linux', osArch: 'arm64' },
    cpu: { cpuNum: 16, used: 20, sys: 12, free: 68 }, mem: { total: 18, used: 0, free: 18 },
    sysFiles: [{ used: '1TB', free: '512GB', usage: 66.67, dirName: '/' }],
    jvm: { name: 'Java', version: '17', used: 64, total: 512, startTime: '2026-07-31 10:44:00', runTime: '10h' } },
};
function result(value: unknown): Reply {
  return { body: Array.isArray(value) ? { code: 200, rows: value, total: value.length } : { code: 200, data: value } };
}
type Chart = { options: Array<{ series: { data: unknown[]; name: string }[] }>; disposed: boolean; resize(): void };
function instruments(delayed = false) {
  const markers: Marker[] = [], maps: LocalMap[] = [];
  class Marker {
    listeners = new Map<string, () => void>();
    title = '';
    constructor(public point: { lng: number; lat: number }) { markers.push(this); }
    setTitle(title: string) { this.title = title; }
    setLabel() {}
    addEventListener(event: string, fn: () => void) { this.listeners.set(event, fn); }
    removeEventListener(event: string, fn: () => void) { if (this.listeners.get(event) === fn) this.listeners.delete(event); }
    trigger(name: string) { this.listeners.get(name)!(); }
  }
  class LocalMap {
    overlays: Marker[] = [];
    enabled = false;
    constructor() { maps.push(this); }
    centers: number[][] = [];
    centerAndZoom(point: { lng: number; lat: number }) { this.centers.push([point.lng, point.lat]); }
    enableScrollWheelZoom() { this.enabled = true; }
    disableScrollWheelZoom() { this.enabled = false; }
    addOverlay(marker: Marker) { this.overlays.push(marker); }
    clearOverlays() { this.overlays = []; }
  }
  const sdk = { Map: LocalMap, Marker, Point: class { constructor(public lng: number, public lat: number) {} }, Label: class { setStyle() {} } };
  const restore = controlledGlobals(delayed ? undefined : sdk);
  const scripts: { onload(): void; onerror(): void }[] = [];
  Object.assign(document, { createElement: () => ({ remove() {} }), head: { appendChild: (item: typeof scripts[number]) => scripts.push(item) },
    getElementById: () => undefined });
  const realDate = Date, interval = globalThis.setInterval, clear = globalThis.clearInterval;
  let serial = 0, now = new Date(2026, 11, 12, 10, 5, 30).getTime();
  const timers = new Map<number, { ms: number; run: () => void }>();
  Object.assign(globalThis, {
    Date: class extends realDate {
      constructor(value?: string | number) { super(value === undefined ? now : value); }
      static now() { return now; }
    },
    setInterval(run: () => void, ms: number) { timers.set(++serial, { ms, run }); return serial; },
    clearInterval(id: number) { timers.delete(id); },
  });
  const listeners = new Set<() => void>(), observers = new Set<() => void>();
  Object.assign(window, {
    innerHeight: 810,
    addEventListener(name: string, fn: () => void) { if (name === 'resize') listeners.add(fn); },
    removeEventListener(name: string, fn: () => void) { if (name === 'resize') listeners.delete(fn); },
  });
  const globals = globalThis as typeof globalThis & { __r09Charts?: Chart[] }, previous = globals.__r09Charts;
  const charts: Chart[] = [];
  globals.__r09Charts = charts;
  Object.defineProperty(globalThis, 'ResizeObserver', { configurable: true, value: class {
    constructor(private fn: () => void) {}
    observe() { observers.add(this.fn); }
    disconnect() { observers.delete(this.fn); }
  } });
  const callbacks = (ms: number) => [...timers.values()].filter(timer => timer.ms === ms).map(timer => timer.run);
  return {
    maps, markers, charts, listeners, observers, scripts, timers, callbacks,
    async fire(ms: number) {
      now += ms;
      for (const run of callbacks(ms)) run();
      await settle();
    },
    async resolveMap() { Object.assign(window, { BMap: sdk }); scripts.at(-1)!.onload(); await settle(); },
    release() {
      restore();
      Object.assign(globalThis, { Date: realDate, setInterval: interval, clearInterval: clear });
      if (previous) globals.__r09Charts = previous;
      else delete globals.__r09Charts;
    },
  };
}
function find(root: MemoryNode, key: string, value: string) {
  const node = all(root).find(n => n.props[key] === value);
  assert.ok(node, key + '=' + value);
  return node;
}
async function screen(options: { permissions?: string[]; delayed?: boolean; missing?: boolean; keep?: boolean;
  custom?: Partial<Record<Source, Handler>> } = {}) {
  const view = options.missing || options.delayed ? await compileClient('views/bigScreen/home.vue', options.missing ? '' : 'controlled-key') : await component('views/bigScreen/home.vue');
  const layout = await component('layout/index.vue');
  const views = { 'iot/device/device-edit': await component('views/iot/device/device-edit.vue'),
    'iot/device/index': await component('views/iot/device/index.vue') };
  const f = harness({
    token: 'controlled', roles: ['viewer'], permissions: options.permissions, views,
    components: { layout, bigScreen: view, admin: views },
    menus: [{ path: '/iot', component: 'Layout', children: [{ path: 'device', component: 'iot/device/index', meta: { title: '设备列表' } }] }],
  });
  const io = instruments(options.delayed), show = ref(true);
  const set = (key: Source, handler: Handler) => f.handlers.set('GET ' + urls[key], handler);
  const calls = (key: Source) => f.calls.filter(c => c.url === urls[key]);
  for (const key of Object.keys(urls) as Source[]) set(key, options.custom?.[key] ?? (() => result(structuredClone(samples[key]))));
  for (const id of [7, 8]) f.handlers.set('GET /iot/device/' + id, () => reply({ ...point, deviceId: id, deviceType: 3, deviceName: '设备' + id }));
  f.handlers.set('GET /iot/device/shortList', () => result([]));
  f.handlers.set('GET /iot/product/list', () => result([]));
  for (const key of ['iot_location_way', 'iot_device_status', 'iot_yes_no', 'iot_product_status', 'iot_device_type']) {
    f.handlers.set('GET /system/dict/data/type/' + key, () => reply([]));
  }
  const m = mountMemory(defineComponent({ setup: () => () => options.keep
    ? h(KeepAlive, () => show.value ? h(view) : null) : h(RouterView) }), f.s);
  m.app.provide(MQTT_FACTORY, async () => new ControlledMqtt());
  m.app.provide(MQTT_URL, () => 'ws://controlled.invalid/mqtt');
  const root = m.container;
  const panel = (name: string) => find(root, 'data-panel', name);
  const read = (name: string) => textOf(panel(name));
  const act = (name: string) => click(find(root, 'data-action', name));
  const toggle = (name: string) => click(find(root, 'data-setting', name));
  const trace = (label: string) => console.log(JSON.stringify({ label, route: f.router.currentRoute.value.fullPath,
    requests: Object.fromEntries((Object.keys(urls) as Source[]).map(k => [k, calls(k).length])),
    timers: [...io.timers.values()].map(timer => timer.ms), listeners: io.listeners.size,
    observers: io.observers.size, maps: io.maps.map(x => x.overlays.length), activeCharts: io.charts.filter(x => !x.disposed).length }));
  const close = () => { try { m.unmount(); } finally { io.release(); } };
  try {
    await f.router.push('/bigScreen');
    m.mount();
    await settle();
    return { ...f, ...io, show, panel, read, act, toggle, set, callsFor: calls, root, trace, close, text: m.text };
  } catch (error) { close(); throw error; }
}
type Screen = Awaited<ReturnType<typeof screen>>;
function released(f: Screen) {
  assert.equal(f.timers.size, 0);
  assert.equal(f.listeners.size, 0);
  assert.equal(f.observers.size, 0);
  assert.ok(f.charts.every(chart => chart.disposed));
  assert.ok(f.markers.every(marker => !marker.listeners.size));
  assert.ok(f.maps.every(map => !map.enabled && !map.overlays.length));
}

test('R18-03 实际八块发起七条只读请求，日志分页、标识符、类型和业务值分离', async () => {
  const f = await screen();
  try {
    f.trace('首轮');
    assert.equal(all(f.root).filter(n => n.props['data-panel']).length, 8);
    for (const key of Object.keys(urls) as Source[]) {
      const calls = f.callsFor(key);
      assert.equal(calls.length, 1, key);
      assert.equal(calls[0].method, 'get');
      assert.equal(calls[0].headers.get('language'), 'zh-CN');
    }
    assert.deepEqual(f.callsFor('monitor')[0].params, { pageNum: 1, pageSize: 20 });
    assert.deepEqual(f.callsFor('alerts')[0].params, { pageNum: 1, pageSize: 5 });
    console.log('左下', f.read('monitor'), '右下', f.read('alerts'));
    assert.match(f.read('monitor'), /LOG0.*temperature0.*属性上报.*0.*功能调用.*事件上报.*设备升级.*设备上线.*设备离线/);
    assert.match(f.read('alerts'), /FUN0.*speed0.*编码 0.*rpm708/);
    assert.doesNotMatch(f.read('alerts'), /LOG|temperature|23.7/);
    assert.doesNotMatch(f.read('monitor'), /FUN|rpm|speed/);
    assert.deepEqual(f.errors, []);
    assert.equal(f.s.tags.visited.some(tag => tag.path === '/bigScreen'), false);
  } finally { f.close(); }
  released(f);
});

test('R18-04 实际图表、设备差额、服务占比与今日累计数遵循开源字段', async () => {
  const f = await screen();
  try {
    const values = (name: string) => all(f.panel(name)).filter(n => n.type === 'dd').map(textOf);
    assert.deepEqual(values('overview'), ['29', '7', '22', '0']);
    assert.deepEqual(values('status'), ['0', '4', '22', '69', '81', '92', '107']);
    assert.deepEqual(values('messages'), ['69', '81']);
    assert.match(f.read('server'), /srv-01.*192.0.2.1.*Linux.*arm64.*16.*18.*Java 17.*64 \/ 512.*32.0%.*0.0%.*66.7%/);
    assert.match(f.read('stats'), /更新于.*10:05:30.*当前与累计/);
    const bar = f.charts.find(c => c.options[0].series.length === 2)!;
    const ring = f.charts.find(c => c !== bar)!;
    console.log('统计图', bar.options[0].series.map(item => item.data), '收发', ring.options[0].series[0].data);
    assert.deepEqual(bar.options[0].series.map(item => item.data), [[0, 2, 3, 4], [17, 19, 23, 29]]);
    assert.deepEqual(ring.options[0].series[0].data, [{ name: '累计发送', value: 69 }, { name: '累计接收', value: 81 }]);
    f.set('overview', () => result({ deviceCount: 0 }));
    f.set('metrics', () => result({ today_send: 0, receive_total: 0 }));
    f.set('server', () => result({ cpu: { used: 0, sys: 0, free: 0 } }));
    f.set('stats', () => result({ connection_total: 0 }));
    await f.fire(60000);
    assert.deepEqual(values('overview'), ['0', '—', '—', '—']);
    assert.deepEqual(values('messages'), ['—', '0']);
    assert.equal(ring.disposed, true);
    assert.doesNotMatch(f.read('server'), /NaN|Infinity|0\.0%/);
    assert.deepEqual(bar.options.at(-1)!.series[1].data, [0, null, null, null]);
  } finally { f.close(); }
});

test('R18-05 秒钟独立，常规60秒与地图120秒更新，保留图表和画布且只有一个 metrics', async () => {
  const f = await screen();
  try {
    const title = find(f.root, 'class', 'canvas'), map = f.maps[0], bar = f.charts[0];
    assert.match(f.text(), /10:05:30.*星期六/);
    await f.fire(1000);
    assert.match(f.text(), /10:05:31/);
    assert.equal(bar.options.length, 1);
    assert.deepEqual([1000, 3000, 60000, 120000].map(ms => f.callbacks(ms).length), [1, 2, 1, 1]);
    await f.fire(60000);
    f.trace('常规一次');
    assert.equal(f.callsFor('metrics').length, 2);
    assert.equal(f.callsFor('map').length, 1);
    assert.equal(f.charts.length, 2);
    assert.equal(bar.options.length, 2);
    assert.equal(find(f.root, 'class', 'canvas'), title);
    await f.fire(120000);
    assert.equal(f.callsFor('map').length, 2);
    assert.equal(f.maps[0], map);
    assert.equal(f.maps.length, 1);
    assert.equal(map.overlays.length, 1);
    let resized = 0;
    bar.resize = () => { resized++; };
    f.observers.forEach(fn => fn());
    assert.equal(resized, 1);
  } finally { f.close(); }
  released(f);
});

test('R18-06 实际设置等比适配与两侧独立滚动，悬停、暂停刷新和恢复互不替代', async () => {
  const f = await screen();
  try {
    const first = (key: string) => textOf(all(f.panel(key)).find(n => n.type === 'li')!);
    const transform = () => find(f.root, 'class', 'canvas').style.transform;
    assert.match(transform()!, /scale\(0.75\)/);
    await f.act('settings');
    await f.toggle('isScale');
    assert.equal(transform(), 'none');
    Object.assign(window, { innerWidth: 1920, innerHeight: 540 });
    f.listeners.forEach(fn => fn());
    await f.toggle('isScale');
    assert.match(transform()!, /scale\(0.5\)/);
    await f.toggle('sbtxSwiper');
    await f.fire(3000);
    assert.match(first('monitor'), /LOG1/);
    assert.match(first('alerts'), /FUN0/);
    await f.toggle('sbtxSwiper');
    await f.toggle('ssyjSwiper');
    await f.fire(3000);
    assert.match(first('monitor'), /LOG0/);
    assert.match(first('alerts'), /FUN1/);
    const list = all(f.panel('alerts')).find(n => n.type === 'ol')!;
    (list.props.onMouseenter as () => void)();
    await settle();
    assert.equal(f.callbacks(3000).length, 0);
    (list.props.onMouseleave as () => void)();
    await f.act('pause');
    f.trace('仅暂停刷新');
    assert.match(f.read('alerts'), /已暂停刷新/);
    assert.equal(f.callbacks(60000).length + f.callbacks(120000).length, 0);
    await f.fire(3000);
    assert.match(first('alerts'), /FUN2/);
    await f.fire(1000);
    assert.equal(f.callsFor('monitor').length, 1);
    await f.act('pause');
    assert.equal(f.callsFor('alerts').length, 2);
    assert.equal(f.callbacks(60000).length, 1);
  } finally { f.close(); }
});

for (const blocked of ['monitor', 'alerts'] as const) {
  test('R18-07 单侧撤权仅停止对应日志，禁止遗留内容或重读 ' + blocked, async () => {
    const f = await screen();
    try {
      const other = blocked === 'monitor' ? 'alerts' : 'monitor';
      f.s.user.permissions = [blocked === 'monitor' ? 'iot:log:list' : 'iot:device:list'];
      await settle();
      await f.fire(60000);
      f.trace('撤权 ' + blocked);
      assert.equal(f.callsFor(blocked).length, 1);
      assert.match(f.read(blocked), /无权/);
      assert.doesNotMatch(f.read(blocked), /FUN|LOG|重试/);
      assert.match(f.read(other), other === 'monitor' ? /temperature/ : /rpm/);
      assert.equal(f.callsFor(other).length, 3);
      assert.match(f.read('server'), /无权/);
      assert.match(f.read('overview'), /无权/);
      assert.equal(f.maps.flatMap(map => map.overlays).length, blocked === 'monitor' ? 0 : 1);
    } finally { f.close(); }
  });

  test('R18-08 单侧失败仅重试本侧，成功空态可重新读取 ' + blocked, async () => {
    const f = await screen({ custom: { [blocked]: () => ({ body: { code: 500 } }) } });
    try {
      const other = blocked === 'monitor' ? 'alerts' : 'monitor';
      assert.match(f.read(blocked), /加载失败/);
      assert.match(f.read(other), /FUN|LOG/);
      f.set(blocked, () => result([]));
      await press(f.panel(blocked), '重试');
      assert.match(f.read(blocked), /暂无数据/);
      f.set(blocked, () => result(samples[blocked]));
      await press(f.panel(blocked), '重试');
      assert.match(f.read(blocked), blocked === 'monitor' ? /temperature/ : /rpm/);
      assert.equal(f.callsFor(other).length, 1);
      assert.equal(f.callsFor(blocked).length, 3);
    } finally { f.close(); }
  });
}

test('R18-09 两块共享指标慢请求、失败、局部重试与迟到结果均只处理一次', async () => {
  const slow = deferred<Reply>();
  const f = await screen({ custom: { metrics: () => slow.promise } });
  try {
    assert.match(f.read('status'), /正在加载/);
    assert.match(f.read('messages'), /正在加载/);
    await f.fire(60000);
    assert.equal(f.callsFor('metrics').length, 1);
    slow.resolve({ body: { code: 500 } });
    await settle();
    assert.match(f.read('status'), /加载失败/);
    assert.match(f.read('messages'), /加载失败/);
    const next = deferred<Reply>();
    f.set('metrics', () => next.promise);
    await press(f.panel('messages'), '重试');
    assert.match(f.read('status'), /正在加载/);
    await f.fire(60000);
    assert.equal(f.callsFor('metrics').length, 2);
    next.resolve(result({ send_total: 0, receive_total: 0 }));
    await settle();
    assert.match(f.read('messages'), /累计发送\s*0.*累计接收\s*0/);
    assert.doesNotMatch(f.read('status'), /失败|加载/);
    f.trace('共享重试');
  } finally { f.close(); }
});

test('R18-10 空统计、空地图、空服务与接口拒绝分开显示，不初始化空图', async () => {
  const f = await screen({ custom: {
    overview: () => result({}), map: () => result([]), stats: () => result(null), metrics: () => result({}),
    server: () => result({}), monitor: () => ({ body: { code: 403 } }),
  } });
  try {
    for (const key of ['overview', 'map', 'stats', 'status', 'messages', 'server']) {
      assert.match(f.read(key), /暂无数据.*重试/);
    }
    assert.match(f.read('monitor'), /无权/);
    assert.match(f.read('alerts'), /FUN0/);
    assert.equal(f.charts.length + f.maps.length, 0);
    f.set('overview', () => result({ deviceCount: 0, deviceOnlineCount: 0, alertCount: 0 }));
    await press(f.panel('overview'), '重试');
    assert.deepEqual(all(f.panel('overview')).filter(n => n.type === 'dd').map(textOf), ['0', '0', '0', '0']);
  } finally { f.close(); }
});

test('R18-11 地图接受零、边界与四状态，排除缺失、空白、越界和非数坐标', async () => {
  const coords = [[0, '0'], [-180, 90], ['180', -90], ['-73.5', '45.0'],
    [null, 10], [20, undefined], [' ', 2], [3, ''], ['abc', 5], [181, 6], [8, -91], ['0x0', true]];
  const rows = coords.map(([longitude, latitude], n) => ({ ...point, deviceId: n + 1, status: n + 1, longitude, latitude }));
  const f = await screen({ custom: { map: () => result(rows) } });
  try {
    assert.equal(f.markers.length, 4);
    assert.deepEqual(f.markers.map(m => [m.point.lng, m.point.lat]), [[0, 0], [-180, 90], [180, -90], [-73.5, 45]]);
    assert.match(f.markers.map(m => m.title).join(' '), /未激活.*禁用.*在线.*离线/);
    assert.match(f.read('map'), /4 \/ 12/);
    f.markers[2].trigger('mouseover');
    await settle();
    console.log('点位提示', f.read('map'));
    assert.match(f.read('map'), /原始设备.*SERIAL7.*在线.*启用.*原始产品.*3.1.*2026-01-01 11:22:33.*自定义定位.*甲站/);
    f.set('map', () => result(rows.slice(4)));
    await f.fire(120000);
    assert.match(f.read('map'), /暂无有效设备坐标/);
    assert.doesNotMatch(f.read('map'), /SERIAL7/);
    assert.equal(f.maps[0].overlays.length, 0);
    assert.ok(f.markers.every(m => m.listeners.size === 0));
  } finally { f.close(); }
});

test('R18-12 地图替换点位解绑旧事件，一次点击仅导航新设备一次，后退恢复大屏', async () => {
  const f = await screen();
  try {
    const oldClick = f.markers[0].listeners.get('click')!;
    f.set('map', () => result([{ ...point, deviceId: 8, serialNumber: 'SERIAL8', longitude: 122 }]));
    await f.fire(120000);
    assert.equal(f.maps.length, 1);
    assert.equal(f.markers[0].listeners.size, 0);
    assert.equal(f.maps[0].overlays[0].point.lng, 122);
    let navigations = 0;
    f.router.beforeEach(to => { if (to.path === '/iot/device-edit') navigations++; });
    oldClick();
    await settle();
    assert.equal(navigations, 0);
    f.maps[0].overlays[0].trigger('click');
    await settle();
    f.trace('更新后点击');
    assert.equal(navigations, 1);
    assert.equal(f.router.currentRoute.value.query.deviceId, '8');
    assert.ok(Number(f.router.currentRoute.value.query.t));
    assert.deepEqual(f.calls.filter(c => /^\/iot\/device\/\d+$/.test(c.url!)).map(c => c.url), ['/iot/device/8']);
    assert.equal(f.markers[1].listeners.size, 0);
    assert.equal(f.callbacks(60000).length, 0);
    assert.ok(f.charts.every(c => c.disposed));
    assert.ok(f.s.tags.visited.some(tag => tag.path === '/iot/device-edit'));
    f.router.back();
    await settle();
    f.trace('历史后退');
    assert.equal(f.router.currentRoute.value.path, '/bigScreen');
    assert.equal(f.callsFor('map').length, 3);
    assert.equal(f.callbacks(120000).length, 1);
    assert.equal(f.maps.at(-1)!.overlays.length, 1);
    assert.equal(f.s.tags.visited.some(tag => tag.path === '/bigScreen'), false);
    f.maps.at(-1)!.overlays[0].trigger('click');
    await settle();
    await press(f.root, f.s.t('iot.back'));
    assert.equal(f.router.currentRoute.value.path, '/iot/device');
    assert.ok(f.s.menus.entries.length > 0);
    assert.equal(f.calls.filter(c => c.url === '/iot/device/shortList').length, 1);
  } finally { f.close(); }
  released(f);
});

test('R18-13 仅有列表权限可看点位和提示，不能打开设备编辑', async () => {
  const f = await screen({ permissions: ['iot:device:list'] });
  try {
    f.markers[0].trigger('click');
    await settle();
    assert.match(f.read('map'), /SERIAL7/);
    assert.ok(!f.read('map').includes(f.s.t('home.openDevice')));
    assert.equal(f.router.currentRoute.value.name, 'BigScreen');
    assert.equal(f.callsFor('alerts').length + f.callsFor('overview').length + f.callsFor('server').length, 0);
    assert.equal(f.callsFor('stats').length, 1);
  } finally { f.close(); }
});

test('R18-14 地图未配置和加载失败隔离，真实加载器共享在途脚本并允许重试', async () => {
  const missing = await screen({ missing: true });
  try {
    assert.match(missing.read('map'), /尚未配置/);
    assert.match(missing.read('monitor'), /LOG0/);
    assert.equal(missing.maps.length + missing.scripts.length, 0);
  } finally { missing.close(); }
  const f = await screen({ delayed: true });
  try {
    assert.equal(f.scripts.length, 1);
    await f.fire(120000);
    assert.equal(f.scripts.length, 1);
    f.scripts[0].onerror();
    await settle();
    assert.match(f.read('map'), /地图加载失败/);
    assert.match(f.read('alerts'), /FUN0/);
    assert.equal(f.charts.length, 2);
    const pending = press(f.panel('map'), '重试');
    await settle();
    assert.equal(f.scripts.length, 2);
    await f.resolveMap();
    await pending;
    assert.equal(f.maps.length, 1);
    assert.equal(f.markers.length, 1);
    assert.equal(f.markers[0].listeners.size, 2);
    f.trace('地图失败后重试');
  } finally { f.close(); }
  released(f);
});

test('R18-15 地图加载等待期间刷新仅保留最新点，离开后迟到不新建地图', async () => {
  for (const leave of [false, true]) {
    const f = await screen({ delayed: true });
    try {
      f.set('map', () => result([{ ...point, longitude: '32.5' }]));
      await f.fire(120000);
      if (leave) await f.act('home');
      await f.resolveMap();
      assert.deepEqual(f.markers.map(m => m.point.lng), leave ? [] : [32.5]);
      assert.equal(f.maps.length, leave ? 0 : 1);
      if (leave) assert.equal(f.callbacks(120000).length, 0);
    } finally { f.close(); }
    released(f);
  }
});

test('R18-16 实际切语更新标题、星期、图例、单位、设置与空错态，旧请求晚到不覆盖', async () => {
  const slow = deferred<Reply>();
  const f = await screen({ custom: { monitor: () => slow.promise } });
  try {
    const source = f.callsFor('monitor')[0];
    f.set('monitor', () => result(logs));
    f.set('alerts', () => result([]));
    f.set('server', () => ({ body: { code: 500 } }));
    await f.act('language');
    await f.act('settings');
    assert.equal(f.callsFor('monitor').at(-1)!.headers.get('language'), 'en-US');
    assert.equal(source.signal?.aborted, true);
    assert.match(f.text(), /Saturday.*IoT operations.*Fit 1920.*Scroll monitoring/);
    assert.match(f.read('monitor'), /Latest 20.*LOG0.*temperature0.*Property/);
    assert.ok(f.read('alerts').includes(f.s.t('app.empty')));
    assert.ok(f.read('server').includes(f.s.t('app.error')));
    assert.match(f.read('messages'), /Cumulative messages.*Total sent.*69/);
    const bar = f.charts.find(chart => chart.options[0].series.length === 2 && !chart.disposed)!;
    assert.deepEqual(bar.options.at(-1)!.series.map(item => item.name), ['Current', 'Cumulative']);
    assert.match(f.markers.at(-1)!.title, /原始设备.*Online/);
    slow.resolve(result([{ serialNumber: 'OLD-LANGUAGE' }]));
    await settle();
    assert.doesNotMatch(f.text(), /OLD-LANGUAGE/);
    f.trace('切语后旧响应返回');
    assert.equal(f.callbacks(60000).length, 1);
    assert.equal(f.callsFor('metrics').length, 2);
    assert.equal(f.markers.filter(m => m.listeners.size).length, 1);
    await f.act('language');
    assert.match(f.text(), /星期六.*物联网运行大屏/);
    assert.equal(f.maps.length, 1);
    assert.equal(f.charts.length, 2);
  } finally { f.close(); }
  released(f);
});

for (const transition of ['暂停', '撤权', '强制改密', '切换用户', '离开', '卸载'] as const) {
  test('R18-17 慢请求和过期轮询回调在上下文变化后失效 ' + transition, async () => {
    const slow = deferred<Reply>();
    const f = await screen({ custom: { monitor: () => slow.promise } });
    let closed = false;
    try {
      const oldRead = f.callsFor('monitor')[0], oldPoll = f.callbacks(60000)[0], oldMap = f.callbacks(120000)[0];
      f.set('monitor', () => result([{ serialNumber: 'NEW-OWNER', identify: 'current' }]));
      if (transition === '暂停') await f.act('pause');
      if (transition === '撤权') f.s.user.permissions = ['iot:log:list'];
      if (transition === '强制改密') f.s.user.requirePassword(f.storage);
      if (transition === '切换用户') {
        f.s.user.begin('session-b', f.storage);
        await settle();
        released(f);
        f.s.user.apply(info(), f.storage);
      }
      if (transition === '离开') await f.act('home');
      if (transition === '卸载') { f.close(); closed = true; }
      await settle();
      const total = f.calls.length;
      oldPoll();
      oldMap();
      slow.resolve(result([{ serialNumber: 'OLD-OWNER' }]));
      await settle();
      f.trace('慢响应 ' + transition);
      assert.equal(oldRead.signal?.aborted, true);
      assert.equal(f.calls.length, total);
      assert.doesNotMatch(f.text(), /OLD-OWNER/);
      if (transition === '切换用户') {
        assert.match(f.read('monitor'), /NEW-OWNER/);
        assert.equal(f.callbacks(60000).length, 1);
      } else if (transition === '撤权') {
        assert.match(f.read('monitor'), /无权/);
        assert.equal(f.callbacks(3000).length, 1);
      } else {
        assert.equal(f.callbacks(60000).length + f.callbacks(120000).length, 0);
        if (transition !== '暂停') assert.ok(f.charts.every(chart => chart.disposed));
      }
    } finally { if (!closed) f.close(); }
    released(f);
  });
}

test('R18-18 KeepAlive 多次停用和激活后仅一组轮询、滚动与监听', async () => {
  const f = await screen({ keep: true });
  try {
    for (let i = 1; i <= 3; i++) {
      f.show.value = false;
      await settle();
      f.trace('停用' + i);
      released(f);
      f.show.value = true;
      await settle();
      f.trace('激活' + i);
      assert.equal(f.callsFor('metrics').length, i + 1);
      assert.equal(f.callsFor('map').length, i + 1);
      assert.equal(f.listeners.size, 1);
      assert.equal(f.observers.size, 2);
      assert.deepEqual([1000, 3000, 60000, 120000].map(ms => f.callbacks(ms).length), [1, 2, 1, 1]);
      assert.equal(f.markers.filter(marker => marker.listeners.size > 0).length, 1);
    }
  } finally { f.close(); }
  released(f);
});

test('R18-19 图表局部组件接收尺寸、类名与深层选项更新，卸载后旧观察器无效', async () => {
  const view = await component('views/bigScreen/components/echart.vue'), f = harness(), io = instruments();
  const options = reactive({ series: [{ name: 'A', type: 'bar', data: [1] }] });
  const m = mountMemory(view, f.s, { id: 'custom', className: 'custom-chart', width: '240px', height: '160px', options });
  try {
    m.mount();
    const host = find(m.container, 'id', 'custom');
    assert.equal(host.props.class, 'custom-chart');
    assert.equal(host.style.width, '240px');
    assert.equal(host.style.height, '160px');
    options.series[0].data[0] = 0;
    await settle();
    const chart = io.charts[0];
    assert.equal(chart.options.length, 2);
    assert.equal(chart.options[1].series[0].data[0], 0);
    const fn = [...io.observers][0];
    let resizes = 0;
    chart.resize = () => { resizes++; };
    fn();
    m.unmount();
    fn();
    assert.equal(resizes, 1);
    assert.equal(chart.disposed, true);
    assert.equal(io.observers.size, 0);
  } finally { io.release(); }
});

test('R18-20 仅注册的消息组件覆盖、两秒隐藏、显式销毁和卸载取消计时', async () => {
  const view = await component('views/bigScreen/components/message.vue'), f = harness();
  const m = mountMemory(view, f.s);
  const vm = m.mount() as unknown as { init(input: Entity): void; destroy(): void };
  const schedule = globalThis.setTimeout, cancel = globalThis.clearTimeout;
  const timers = new Map<number, () => void>();
  let serial = 0;
  Object.assign(globalThis, {
    setTimeout(run: () => void, ms: number) { assert.equal(ms, 2000); timers.set(++serial, run); return serial; },
    clearTimeout(id: number) { timers.delete(id); },
  });
  try {
    vm.init({ text: '首条' });
    await settle();
    assert.equal(find(m.container, 'role', 'status').props.class, 'success');
    for (const type of ['warning', 'info', 'error']) {
      vm.init({ type, text: '覆盖' });
      await settle();
      assert.equal(timers.size, 1);
      assert.equal(find(m.container, 'role', 'status').props.class, type);
      assert.doesNotMatch(m.text(), /首条/);
    }
    [...timers.values()][0]();
    await settle();
    assert.doesNotMatch(m.text(), /覆盖/);
    vm.init({ text: '销毁' });
    vm.destroy();
    assert.equal(timers.size, 0);
    vm.init({ text: '卸载' });
  } finally {
    m.unmount();
    Object.assign(globalThis, { setTimeout: schedule, clearTimeout: cancel });
  }
  assert.equal(timers.size, 0);
});

test('R18-21 无标题容器保留插槽，重新获取保留行高与原点击事件', async () => {
  const panel = await component('views/bigScreen/components/item-wrap.vue');
  const retry = await component('views/bigScreen/components/reacquire.vue');
  const f = harness(), events: unknown[] = [];
  const m = mountMemory(defineComponent({ setup: () => () => h(panel, {}, {
    default: () => h(retry, { onOnclick: (value: unknown) => events.push(value) }, { default: () => '重读本项' }),
  }) }), f.s);
  try {
    m.mount();
    assert.equal(all(m.container).filter(n => n.type === 'h2').length, 0);
    const button = all(m.container).find(n => n.type === 'button')!;
    assert.match(textOf(button), /重读本项/);
    assert.equal(button.style.lineHeight, '200px');
    const event = {};
    (button.props.onClick as (e: object) => void)(event);
    assert.equal(events.length, 1);
    assert.equal(events[0], event);
  } finally { m.unmount(); }
});

test('R18-22 后台读取与暂停期间保留可见数据对应的上次更新时间', async () => {
  const f = await screen();
  const old = deferred<Reply>();
  try {
    const initial = f.read('stats');
    f.set('stats', () => old.promise);
    await f.fire(60000);
    const pending = f.read('stats');
    await f.act('pause');
    const paused = f.read('stats');
    console.log('R18-22', { initial, pending, paused });
    for (const text of [initial, pending, paused]) assert.match(text, /更新于 2026-12-12 10:05:30/);
    assert.match(pending, /正在加载/);
    assert.match(paused, /已暂停刷新/);
    assert.equal(f.charts.length, 2);
    old.resolve(result({ session_count: 999 }));
    await settle();
    assert.equal(f.read('stats'), paused);
    assert.equal(f.charts[0].options.length, 1);
  } finally { f.close(); }
});

test('R18-23 地图首个有效位置变化时跟随，普通刷新、切语不反复重置视野', async () => {
  const f = await screen();
  try {
    const map = f.maps[0];
    await f.fire(120000);
    f.set('map', () => result([{ ...point, longitude: -71.5, latitude: 43 }]));
    await f.fire(120000);
    await f.act('language');
    console.log('R18-23', { centers: map.centers, point: map.overlays[0].point });
    assert.equal(f.maps.length, 1);
    assert.deepEqual(map.centers, [[0, 0], [-71.5, 43]]);
    assert.equal(map.overlays.length, 1);
  } finally { f.close(); }
});

test('R18-24 接口仅有无关计数时不显示无内容图表，已有零值正常展示', async () => {
  const f = await screen({ custom: {
    stats: () => result({ code: 200 }), metrics: () => result({ today_send: 0 }),
  } });
  try {
    console.log('R18-24', { stats: f.read('stats'), messages: f.read('messages'), status: f.read('status') });
    assert.match(f.read('stats'), /暂无数据/);
    assert.match(f.read('messages'), /暂无数据/);
    assert.match(f.read('status'), /今日发送\s*0/);
    assert.equal(f.charts.length, 0);
    f.set('metrics', () => result({ send_total: 0, receive_total: 0 }));
    await press(f.panel('messages'), '重试');
    assert.equal(f.callsFor('metrics').length, 2);
    assert.match(f.read('messages'), /累计发送\s*0.*累计接收\s*0/);
    assert.equal(f.charts.length, 1);
  } finally { f.close(); }
});

function preferenceWrites(f: Screen) {
  return f.calls.filter(c => c.url === '/app/preferences/addOrUpdate').map(c => JSON.parse(String(c.data)));
}
function screenResources(f: Screen) {
  return {
    timers: [...f.timers.values()].map(x => x.ms).sort(), listeners: f.listeners.size, observers: f.observers.size,
    charts: f.charts.length, active: f.charts.filter(chart => !chart.disposed).length,
    maps: f.maps.length, subscriptions: f.markers.filter(marker => marker.listeners.size).length,
    reads: Object.keys(urls).map(k => f.callsFor(k as Source).length),
  };
}
const screenFeedback = (f: Screen) => {
  const node = all(f.root).find(n => n.props.class === 'language-feedback');
  return node && textOf(node).trim();
};
const screenRetry = (f: Screen) => all(f.root).find(n => n.props['data-action'] === 'language-retry');

for (const lang of ['en-US', 'zh-CN'] as const) {
  test('R27 固定大屏原地重试，保留暂停、设置和资源 ' + lang, async () => {
    const f = await screen();
    try {
      if (lang === 'zh-CN') await f.act('language');
      await f.act('settings'); await f.toggle('sbtxSwiper');
      await f.act('pause');
      const start = preferenceWrites(f).length;
      const replies = preferenceReplies[lang];
      const expected = lang === 'en-US' ? [replies.session, replies.save, replies.same] : [replies.save, replies.session, replies.same];
      const startState = screenResources(f);
      const beforeMenus = f.calls.filter(c => c.url === '/getRouters').length;
      const route = f.router.currentRoute.value.fullPath;
      for (const [index, body] of expected.entries()) {
        f.handlers.set(preferencesPath, () => ({ body }));
        await f.act(index === 0 ? 'language' : 'language-retry');
        const button = screenRetry(f);
        const requests = preferenceWrites(f).slice(start);
        const state = screenResources(f);
        console.log('R27-SCREEN', JSON.stringify({ lang, index, body, requests, message: screenFeedback(f) ?? f.warnings.at(-1),
          retry: button && textOf(button).trim(), title: button?.props.title, route: f.router.currentRoute.value.fullPath,
          local: f.storage.getItem('language'), paused: find(f.root, 'data-action', 'pause').props['aria-pressed'],
          open: find(f.root, 'data-action', 'settings').props['aria-expanded'], state }));
        assert.deepEqual(requests, Array(index + 1).fill({ language: lang }));
        assert.equal(f.s.preferences.language, lang);
        assert.equal(f.storage.getItem('language'), lang);
        assert.equal(f.router.currentRoute.value.fullPath, route);
        assert.equal(find(f.root, 'data-action', 'pause').props['aria-pressed'], true);
        assert.equal(find(f.root, 'data-action', 'settings').props['aria-expanded'], true);
        assert.equal(find(f.root, 'data-setting', 'sbtxSwiper').props['aria-checked'], false);
        assert.equal(textOf(find(f.root, 'data-action', 'language')).trim(), lang === 'en-US' ? '中文' : 'English');
        assert.equal(f.calls.filter(c => c.url === '/getRouters').length, beforeMenus + 1);
        assert.deepEqual(state, startState);
        if (index < 2) {
          assert.ok(button, '缺少同语言重试');
          assert.equal(textOf(button).trim(), f.s.t('app.retry'));
          assert.equal(button.props.title, body.msg);
          assert.equal(screenFeedback(f), body.msg);
          assert.deepEqual(f.warnings, []);
        } else {
          assert.equal(button, undefined);
          assert.equal(screenFeedback(f), undefined);
          assert.deepEqual(f.warnings, []);
        }
      }
      await f.act('pause');
      assert.equal(f.callbacks(60000).length, 1);
      assert.equal(f.callbacks(120000).length, 1);
      assert.equal(f.charts.length, 2);
      assert.equal(f.maps.length, 1);
      assert.equal(f.markers.filter(m => m.listeners.size).length, 1);
      await f.act('home');
      assert.equal(f.router.currentRoute.value.path, '/index');
      assert.equal(screenRetry(f), undefined);
    } finally { f.close(); }
    released(f);
  });
}

test('R27 固定大屏切语后旧失败晚到，运行中的轮询和图表不重复创建', async () => {
  const f = await screen();
  try {
    const slow = deferred<Reply>();
    f.handlers.set(preferencesPath, () => slow.promise);
    const first = f.act('language'); await settle();
    f.handlers.set(preferencesPath, () => { throw Error('controlled network'); });
    const last = f.act('language'); await settle();
    slow.resolve({ body: preferenceReplies['en-US'].session });
    await Promise.all([first, last]);
    const state = screenResources(f);
    assert.deepEqual(f.warnings, []);
    assert.equal(f.s.preferences.language, 'zh-CN');
    assert.match(screenFeedback(f)!, /本地.*确认/);
    assert.equal(screenRetry(f)?.props.title, screenFeedback(f));
    f.handlers.set(preferencesPath, () => ({ body: { code: 0, data: 1, msg: '' } }));
    await f.act('language-retry');
    assert.deepEqual(preferenceWrites(f), [{ language: 'en-US' }, { language: 'zh-CN' }, { language: 'zh-CN' }]);
    assert.equal(screenRetry(f), undefined);
    assert.equal(f.router.currentRoute.value.fullPath, '/bigScreen');
    assert.deepEqual(screenResources(f), state);
    assert.equal(f.callbacks(60000).length, 1);
    assert.equal(f.callbacks(120000).length, 1);
    assert.equal(f.charts.length, 2);
    assert.equal(f.maps.length, 1);
    assert.equal(state.subscriptions, 1);
    f.trace('R27 等待旧响应后的同语言重试');
  } finally { f.close(); }
  released(f);
});

test('R27 固定大屏离开后迟到的重试不会跳回或恢复已释放的资源', async () => {
  const f = await screen();
  try {
    f.handlers.set(preferencesPath, () => ({ body: preferenceReplies['en-US'].save }));
    await f.act('language');
    assert.ok(screenRetry(f), '大屏缺少独立重试入口');
    const wait = deferred<Reply>();
    f.handlers.set(preferencesPath, () => wait.promise);
    const retry = f.act('language-retry'); await settle();
    await f.router.push('/401'); await settle();
    released(f);
    const state = screenResources(f);
    wait.resolve({ body: preferenceReplies['en-US'].same });
    await retry; await settle();
    assert.equal(f.router.currentRoute.value.path, '/401');
    assert.equal(preferenceWrites(f).length, 2);
    assert.equal(screenRetry(f), undefined);
    assert.deepEqual(screenResources(f), state);
    released(f);
  } finally { f.close(); }
  released(f);
});

test('R27 固定大屏多行提示要求核对，不反复写入，仍可切换另一语言', async () => {
  const f = await screen();
  try {
    const conflict = preferenceReplies['en-US'].conflict;
    f.handlers.set(preferencesPath, () => ({ body: conflict }));
    await f.act('language');
    assert.equal(screenFeedback(f), conflict.msg);
    assert.equal(screenRetry(f), undefined);
    assert.deepEqual(f.warnings, []);
    assert.equal(preferenceWrites(f).length, 1);
    f.handlers.set(preferencesPath, () => ({ body: preferenceReplies['zh-CN'].same }));
    await f.act('language');
    assert.deepEqual(preferenceWrites(f), [{ language: 'en-US' }, { language: 'zh-CN' }]);
    assert.equal(screenFeedback(f), undefined);
    assert.equal(f.router.currentRoute.value.fullPath, '/bigScreen');
  } finally { f.close(); }
  released(f);
});

async function returnHome(f: Screen) {
  const listeners = [...f.listeners];
  await f.act('home'); await settle();
  assert.equal(f.router.currentRoute.value.fullPath, '/index');
  find(f.root, 'class', 'language-select');
  assert.equal(all(f.root).some(n => n.props['data-action'] === 'language'), false);
  assert.ok(listeners.every(listener => !f.listeners.has(listener)));
  assert.equal(f.timers.size, 0);
  assert.equal(f.observers.size, 0);
  assert.ok(f.charts.every(chart => chart.disposed));
  assert.ok(f.markers.every(marker => !marker.listeners.size));
  assert.ok(f.maps.every(map => !map.enabled && !map.overlays.length));
}

const languageRetries = (f: Screen) => all(f.root).filter(n => n.type === 'button' && textOf(n).trim() === f.s.t('app.retry'));

for (const lang of ['en-US', 'zh-CN'] as const) {
  for (const action of ['language', 'language-retry'] as const) {
    for (const kind of ['conflict', 'save', 'session', 'network', 'same', 'success'] as const) {
      test(['R28 大屏请求返回时已到首页', lang, action, kind].join(' '), async () => {
        const f = await screen();
        try {
          if (lang === 'zh-CN') await f.act('language');
          const replies = preferenceReplies[lang];
          const start = preferenceWrites(f).length;
          const requests = action === 'language' ? 1 : 2;
          if (action === 'language-retry') {
            f.handlers.set(preferencesPath, () => ({ body: replies.save }));
            await f.act('language');
            assert.equal(screenFeedback(f), replies.save.msg);
            assert.ok(screenRetry(f));
          }
          const wait = deferred<Reply>();
          f.handlers.set(preferencesPath, async () => {
            const result = await wait.promise;
            if (kind === 'network') throw Error('controlled network');
            return result;
          });
          const pending = f.act(action); await settle();
          const writes = () => preferenceWrites(f).slice(start);
          assert.deepEqual(writes(), Array(requests).fill({ language: lang }));
          assert.equal(f.router.currentRoute.value.fullPath, '/bigScreen');
          assert.equal(screenFeedback(f), undefined);
          await returnHome(f);
          const state = screenResources(f);
          const menus = () => f.calls.filter(c => c.url === '/getRouters').length;
          const menuCount = menus();
          assert.deepEqual(f.warnings, []);
          assert.equal(languageRetries(f).length, 0);
          const body = kind === 'network' ? null : kind === 'success' ? { code: 0, data: 1, msg: '' } : replies[kind];
          wait.resolve({ body }); await pending; await settle();

          const buttons = languageRetries(f);
          const message = body === null ? f.s.t('app.preferenceUnconfirmed') : body.code ? body.msg : undefined;
          const retryable = !!message && kind !== 'conflict';
          console.log('R28-HOME', JSON.stringify({ lang, action, kind, body, writes: writes(), before: state,
            route: f.router.currentRoute.value.fullPath, local: f.storage.getItem('language'), warnings: f.warnings,
            retry: buttons.map(n => n.props.title), inline: screenFeedback(f) ?? null, after: screenResources(f) }));
          assert.equal(f.storage.getItem('language'), lang);
          assert.equal(f.s.preferences.language, lang);
          assert.deepEqual(writes(), Array(requests).fill({ language: lang }));
          assert.deepEqual(f.warnings, message ? [message] : []);
          assert.equal(screenFeedback(f), undefined);
          assert.equal(buttons.length, retryable ? 1 : 0);
          if (retryable) {
            assert.equal(buttons[0].props.title, message);
            f.handlers.set(preferencesPath, () => ({ body: replies.same }));
            await click(buttons[0]); await settle();
            assert.deepEqual(writes(), Array(requests + 1).fill({ language: lang }));
            assert.equal(languageRetries(f).length, 0);
            assert.deepEqual(f.warnings, [message]);
          }
          assert.deepEqual(f.errors, []);
          assert.equal(menus(), menuCount);
          assert.equal(f.router.currentRoute.value.fullPath, '/index');
          assert.deepEqual(screenResources(f), state);
        } finally { f.close(); }
        released(f);
      });
    }
  }
}

for (const event of ['新选择', '换用户', '退出', '强制改密']) {
  test('R28 回首页后忽略旧选择或旧登录的迟到冲突 ' + event, async () => {
    const f = await screen();
    try {
      const wait = deferred<Reply>();
      f.handlers.set(preferencesPath, () => wait.promise);
      const pending = f.act('language'); await settle();
      await returnHome(f);
      let next: Promise<void> | undefined;
      if (event === '新选择') {
        f.handlers.set(preferencesPath, () => ({ body: preferenceReplies['zh-CN'].same }));
        next = f.s.setLanguage('zh-CN');
      }
      if (event === '换用户') {
        f.s.clearSession(); f.s.user.begin('controlled-next', f.storage);
        f.s.user.apply({ ...info(), user: { ...info().user, userId: 2 } }, f.storage);
      }
      if (event === '退出') await f.s.logout();
      if (event === '强制改密') await f.s.passwordRequired();
      const route = f.router.currentRoute.value.fullPath;
      wait.resolve({ body: preferenceReplies['en-US'].conflict });
      await Promise.all([pending, next]); await settle();
      assert.equal(f.router.currentRoute.value.fullPath, route);
      assert.deepEqual(f.warnings, []);
      assert.equal(f.s.languageFeedback.value, undefined);
      assert.equal(languageRetries(f).length, 0);
      assert.deepEqual(preferenceWrites(f).map(p => p.language), event === '新选择' ? ['en-US', 'zh-CN'] : ['en-US']);
      if (event === '新选择') assert.equal(f.s.preferences.language, 'zh-CN');
    } finally { f.close(); }
    released(f);
  });
}

test('R28 首页发起切语后进入大屏，只在大屏显示一次，回首页不重放', async () => {
  const f = await screen();
  try {
    await returnHome(f);
    const wait = deferred<Reply>();
    f.handlers.set(preferencesPath, () => wait.promise);
    const change = find(f.root, 'class', 'language-select').props.onChange as (value: string) => Promise<void>;
    const pending = change('en-US'); await settle();
    await f.router.push('/bigScreen'); await settle();
    const body = preferenceReplies['en-US'].conflict;
    wait.resolve({ body }); await pending; await settle();
    assert.equal(screenFeedback(f), body.msg);
    assert.equal(screenRetry(f), undefined);
    assert.deepEqual(f.warnings, []);
    await returnHome(f);
    assert.deepEqual(f.warnings, []);
    assert.deepEqual(preferenceWrites(f), [{ language: 'en-US' }]);
  } finally { f.close(); }
  released(f);
});

test('R28 首页已提示多行冲突，再进大屏不重放', async () => {
  const f = await screen();
  try {
    await returnHome(f);
    const body = preferenceReplies['en-US'].conflict;
    f.handlers.set(preferencesPath, () => ({ body }));
    await f.s.setLanguage('en-US'); await settle();
    assert.deepEqual(f.warnings, [body.msg]);
    await f.router.push('/bigScreen'); await settle();
    assert.equal(screenFeedback(f), undefined);
    assert.equal(screenRetry(f), undefined);
    assert.deepEqual(f.warnings, [body.msg]);
    assert.deepEqual(preferenceWrites(f), [{ language: 'en-US' }]);
  } finally { f.close(); }
  released(f);
});
