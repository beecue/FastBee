import { test } from 'node:test';
import assert from 'node:assert/strict';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { harness } from './harness';
import { controlledGlobals, mountMemory } from './memory-renderer';
import { ControlledMqtt, reply } from './r09-fixture';
import { all, component, settle, update } from './r13-fixture';
import { MQTT_FACTORY, MQTT_URL } from '../src/core/iot-mqtt';

test('R15 OPT-26 设备语言重载与跨标签返回保留手填筛选，实际设备查询变化仍重新读取', async () => {
  const restore = controlledGlobals();
  const layout = await component('layout/index.vue'), device = await component('views/iot/device/index.vue');
  const f = harness({ token: 'controlled', roles: ['viewer'], permissions: ['iot:device:list'],
    components: { layout, admin: { 'iot/device/device-edit': await component('views/iot/device/device-edit.vue') } },
    menus: [{ path: '/iot', component: 'Layout', children: [{ path: 'device', component: 'iot/device/index' }] }],
    views: { 'iot/device/index': device } });
  const endpoint = '/iot/device/shortList';
  f.handlers.set('GET ' + endpoint, () => reply([]));
  for (const dict of ['iot_device_status','iot_yes_no']) f.handlers.set('GET /system/dict/data/type/' + dict, () => reply([]));
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), f.s);
  m.app.provide(MQTT_FACTORY, async () => new ControlledMqtt());
  m.app.provide(MQTT_URL, () => 'ws://controlled.invalid/mqtt');
  const calls = () => f.calls.filter(c => c.url === endpoint);
  const url = '/iot/device?sn=unit-a&productId=17#list';
  try {
    await f.router.push(url);
    m.mount();
    await settle();
    const row = all(m.container).find(n => n.props.label === f.s.t('iot.field.deviceName'));
    assert.ok(row);
    const input = all(row).find(n => typeof n.props['onUpdate:modelValue'] === 'function');
    assert.ok(input);
    update(input, '保留筛选');
    await settle();
    assert.equal(calls().length, 1);
    await f.s.setLanguage('en-US');
    await settle();
    console.log('设备语言重载后', calls().length, input.props['model-value']);
    assert.equal(input.props['model-value'], '保留筛选');
    assert.equal(calls().length, 2);
    assert.equal(calls()[1]?.params.deviceName, '保留筛选');
    await f.router.push('/user/profile?sn=another');
    await settle();
    await f.router.push(url);
    await settle();
    assert.ok(all(m.container).includes(input), '返回原设备页');
    assert.equal(input.props['model-value'], '保留筛选');
    assert.equal(calls().length, 2);
    await f.router.push('/iot/device?sn=unit-b&productId=18&groupId=3');
    await settle();
    assert.equal(calls().length, 3);
    assert.equal(calls()[2]?.params.serialNumber, 'unit-b');
    assert.equal(calls()[2]?.params.productId, '18');
    assert.equal(calls()[2]?.params.groupId, '3');
    assert.equal(input.props['model-value'], '');
    await f.router.push('/iot/device?sn=unit-b&productId=18&groupId=3&t=2');
    await settle();
    assert.equal(calls().length, 4);
  } finally { m.unmount(); restore(); }
});
