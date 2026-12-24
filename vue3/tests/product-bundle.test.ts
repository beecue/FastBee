import assert from 'node:assert/strict';
import { test } from 'node:test';
import { all, buttons, click, fixture, reply, route } from './r09-fixture';
import { settle, type MemoryNode } from './memory-renderer';
import { createProductBundleApi } from '../src/api/iot/productBundle';
import { deviceListVersion } from '../src/views/iot/device/list-version';

const path = '/iot/product/importBundle';
const component = 'views/iot/product/ProductBundleImport.vue';
const source = '{"targetProductId":0,"devices":[{"deviceName":"传感器","serialNumber":"TEMP_001"}]}';
const file = () => new File([source], 'devices.json', { type: 'application/json' });
const result = (dryRun: boolean) => reply({ valid: true, productId: 9, productCount: 0,
  thingsModelCount: 0, deviceCount: 1, requiresPublish: false, dryRun, errors: [] });

async function upload(root: MemoryNode, value: File) {
  const input = all(root).find(node => node.type === 'input' && node.props.type === 'file');
  assert.ok(input);
  await (input.props.onChange as (event: unknown) => Promise<void>)({ target: { files: [value] } });
  await settle();
}

test('联合导入沿用登录请求工厂，原文件、目标 ID 和预检标记分开发送', async () => {
  const f = fixture();
  const api = createProductBundleApi(f.s.http);
  f.handlers.set('GET ' + path + '/template', () => ({ body: { _instructions: {}, targetProductId: 0 } }));
  const blob = await api.template('device');
  assert.equal(JSON.parse(await blob!.text()).targetProductId, 0);
  assert.equal(f.calls.at(-1)?.params.kind, 'device');
  f.handlers.set('POST ' + path, config => {
    const body = config.data as FormData;
    return result(body.get('dryRun') === 'true');
  });
  for (const preview of [true, false]) {
    const response = await api.submit(file(), preview, '9');
    assert.equal(response?.dryRun, preview);
    const body = f.calls.at(-1)?.data as FormData;
    assert.equal(body.get('targetProductId'), '9');
    assert.equal(await (body.get('file') as File).text(), source);
    assert.equal(body.get('dryRun'), String(preview));
  }
  f.handlers.set('POST ' + path, () => ({ body: { code: 403, msg: 'denied' } }));
  await assert.rejects(api.submit(file(), false));
  f.handlers.set('POST ' + path, () => result(false));
  assert.equal(await api.submit(file(), true), null);
});

test('产品列表按权限显示入口，没有新增权限时不可打开', async () => {
  for (const permission of ['', 'iot:product:add', 'iot:device:add']) {
    const f = fixture(['iot:product:list', permission].filter(Boolean), ['tenant']);
    await route(f);
    const m = await f.mount('views/iot/product/index.vue');
    try {
      m.mount();
      await settle();
      assert.equal(buttons(m.container, 'JSON 联合导入').length, permission ? 1 : 0);
    } finally { m.unmount(); }
  }
});

test('切换目标、替换文件或取消确认不会误提交，成功后不可重复提交', async () => {
  const f = fixture();
  await route(f);
  let saved = 0;
  const m = await f.mount(component, { onSuccess: () => { saved++; } });
  const button = (name: string) => buttons(m.container, name)[0]!;
  const select = async (id: string) => {
    const node = all(m.container).find(n => n.props.id === 'bundle-target');
    assert.ok(node);
    (node.props['onUpdate:modelValue'] as (id: string) => void)(id);
    await settle();
  };
  const posts = () => f.calls.filter(call => call.url === path);
  f.handlers.set('POST ' + path, config => result((config.data as FormData).get('dryRun') === 'true'));
  try {
    m.mount();
    await settle();
    await upload(m.container, file());
    await select('9');
    await click(button('确认导入'));
    assert.equal(posts().length, 0);
    await click(button('预检'));
    assert.equal(button('确认导入').props.disabled, false);
    await select('10');
    assert.equal(button('确认导入').props.disabled, true);
    await click(button('预检'));
    await upload(m.container, file());
    assert.equal(button('确认导入').props.disabled, true);
    await select('9');
    await click(button('预检'));
    f.s.confirm = async () => false;
    await click(button('确认导入'));
    assert.equal(posts().length, 3);
    assert.equal(deviceListVersion(f.s), 0);
    f.s.confirm = async () => true;
    const submit = button('确认导入');
    await Promise.all([click(submit), click(submit)]);
    assert.equal(saved, 1);
    assert.equal(deviceListVersion(f.s), 1);
    assert.equal(posts().length, 4);
    assert.ok(m.text().includes('导入成功'));
  } finally { m.unmount(); }
});

test('不合法文件、失败的预检和确认期间权限变化均阻止写入', async () => {
  const f = fixture();
  await route(f);
  let closed = false;
  const m = await f.mount(component, { onClose: () => { closed = true; } });
  const button = (name: string) => buttons(m.container, name)[0]!;
  try {
    m.mount();
    await settle();
    for (const bad of [new File(['{}'], 'wrong.txt'), new File(['{'], 'bad.json')]) {
      await upload(m.container, bad);
      assert.equal(button('预检').props.disabled, true);
    }
    await upload(m.container, file());
    f.handlers.set('POST ' + path, () => reply({ dryRun: true, valid: false,
      errors: [{ path: 'targetProductId', code: 'target', message: '请选择产品' }] }));
    await click(button('预检'));
    assert.ok(m.text().includes('targetProductId'));
    assert.equal(button('确认导入').props.disabled, true);
    f.handlers.set('POST ' + path, () => result(true));
    await click(button('预检'));
    f.s.confirm = async () => { f.s.user.permissions = ['iot:product:list']; return true; };
    await click(button('确认导入'));
    assert.equal(closed, true);
    assert.equal(f.calls.filter(call => call.url === path).length, 2);
  } finally { m.unmount(); }
});
