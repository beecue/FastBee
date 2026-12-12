import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { harness } from './harness';
import { controlledGlobals, mountMemory } from './memory-renderer';
import { ControlledMqtt, controlledDevice, reply } from './r09-fixture';
import { all, component, settle, update } from './r13-fixture';
import { MQTT_FACTORY, MQTT_URL } from '../src/core/iot-mqtt';

for (const interrupted of [false, true]) {
  test('R16 OPT-30 设备列表' + (interrupted ? '请求中' : '已完成') + '切到岗位页换语言，仅在返回后有效重读一次', async () => {
    const restore = controlledGlobals();
    const device = 'iot/device/index', post = 'system/post/index';
    const layout = await component('layout/index.vue');
    const f = harness({ token: 'controlled', roles: ['viewer'], permissions: ['iot:device:list', 'system:post:list'],
      components: { layout, admin: { 'iot/device/device-edit': await component('views/iot/device/device-edit.vue') } },
      views: { [device]: await component('views/' + device + '.vue'), [post]: await component('views/' + post + '.vue') },
      menus: [{ path: '/iot', component: 'Layout', children: [{ path: 'device', component: device }] },
        { path: '/system', component: 'Layout', children: [{ path: 'post', component: post }] }] });
    const reads: string[] = [], posts: string[] = [], clients: ControlledMqtt[] = [];
    let finish!: () => void;
    const delayed = new Promise<void>(done => { finish = done; });
    f.handlers.set('GET /iot/device/shortList', async config => {
      const first = !reads.length;
      reads.push(f.s.preferences.language + '/' + String(config.params.deviceName ?? ''));
      if (first && interrupted) await delayed;
      return reply([{ ...controlledDevice, deviceName: first ? '旧设备' : 'Device' }], { total: 2 });
    });
    f.handlers.set('GET /system/post/list', () => { posts.push(f.s.preferences.language); return reply([]); });
    for (const key of ['iot_device_status', 'iot_yes_no', 'sys_normal_disable']) {
      f.handlers.set('GET /system/dict/data/type/' + key, () => reply([]));
    }
    const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), f.s);
    m.app.provide(MQTT_FACTORY, async () => {
      const client = new ControlledMqtt();
      clients.push(client);
      return client;
    }).provide(MQTT_URL, () => 'ws://controlled.invalid/mqtt');
    const topics = () => clients.filter(c => !c.closed).flatMap(c => c.subscriptions.flat());
    const list = '/iot/device?productId=9', other = '/system/post';
    async function go(path: string) { await f.router.push(path); await settle(); }
    try {
      await go(list);
      m.mount();
      await settle();
      const row = all(m.container).find(n => n.props.label === f.s.t('iot.field.deviceName'));
      assert.ok(row);
      const input = all(row).find(n => typeof n.props['onUpdate:modelValue'] === 'function');
      assert.ok(input);
      update(input, 'Device');
      await go(other);
      await f.s.setLanguage('en-US');
      await settle();
      const whileAway = reads.length;
      assert.deepEqual(topics(), []);
      await go(list);
      finish();
      await settle();
      console.log(JSON.stringify({ label: interrupted ? '在途后台换语言' : '已完成后台换语言', whileAway, reads, posts, topics: topics() }));
      assert.deepEqual(reads, ['zh-CN/', 'en-US/Device']);
      assert.equal(whileAway, 1);
      assert.equal(input.props['model-value'], 'Device');
      assert.ok(all(m.container).some(n => n.text === 'Device'));
      assert.equal(all(m.container).some(n => n.text === '旧设备'), false);
      assert.deepEqual(topics(), ['/+/SERIAL7/status/post']);
      await go(other);
      assert.deepEqual(posts, ['zh-CN', 'en-US']);
      await go(list);
      assert.equal(reads.length, 2);
      assert.deepEqual(f.errors, []);
    } finally { finish(); m.unmount(); restore(); }
  });
}
