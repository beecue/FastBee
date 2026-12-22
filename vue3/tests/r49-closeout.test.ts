import assert from 'node:assert/strict';
import { test } from 'node:test';
import { reactive } from 'vue';
import { all, buttons, fixture, reply } from './r09-fixture';
import { deferred, press, settle } from './r13-fixture';
import type { Entity } from '../src/types/admin';

const path = 'views/iot/product/product-things-model.vue';
const product = () => reactive({ productId: 9, status: 2 });
const row = (i: number) => ({
  identifier: 'k' + i, modelName: '名称 ' + i, type: i % 3 + 1,
  isReadonly: 0, isHistory: false, isSharePerm: 0, isChart: false, isMonitor: 0,
  specs: JSON.stringify({ type: 'object', children: [{ min: 0, required: false }] }),
  modelId: i + 1, unrelated: 'exclude',
});
interface Preview {
  model: { state: { query: Entity }; load(): Promise<void> };
  showJson(): Promise<void>;
  json: string;
}

// 内存渲染器不会播放弹窗动画，按真实弹窗顺序派发 opened。
async function openPreview(container: Parameters<typeof all>[0]) {
  const opened = all(container).find(n => typeof n.props.onOpened === 'function')?.props.onOpened;
  if (typeof opened === 'function') opened();
  await settle();
}

for (const size of [0, 11, 100, 103]) {
  test('R49 物模型预览范围与分组 ' + size, async () => {
    const f = fixture(['iot:device:list']);
    const models = Array.from({ length: size }, (_, i) => row(i));
    f.handlers.set('GET /iot/model/list', ({ params: p }) =>
      reply(models.slice((p.pageNum - 1) * p.pageSize, p.pageNum * p.pageSize), { total: size }));
    const m = await f.mount(path, { product: product() });
    try {
      const v = m.mount() as unknown as Preview;
      await settle();
      if (size > 10) {
        v.model.state.query.pageNum = 2;
        await v.model.load();
      }
      await v.showJson();
      await settle();
      await openPreview(m.container);
      const last = f.calls.filter(c => c.url === '/iot/model/list').at(-1)!;
      assert.deepEqual(last.params, { productId: 9, pageNum: 1, pageSize: 100 });
      assert.equal(v.model.state.query.pageNum, size > 10 ? 2 : 1);
      assert.equal(v.model.state.query.pageSize, 10);
      const data = JSON.parse(v.json);
      for (const [index, key] of ['properties', 'functions', 'events'].entries()) {
        assert.deepEqual(data[key], models.slice(0, 100).filter(r => r.type === index + 1).map(r => ({
          id: r.identifier, name: r.modelName, isHistory: false, isReadonly: 0, isSharePerm: 0,
          ...(index === 0 ? { isChart: false, isMonitor: 0 } : {}),
          datatype: { type: 'object', children: [{ min: 0, required: false }] },
        })));
      }
      assert.ok(f.editors.at(-1)?.readonlyValue);
      assert.equal(f.editors.at(-1)?.content, v.json);
      if (size > 100) assert.ok(m.text().includes('103') && m.text().includes('100'));
    } finally { m.unmount(); }
  });
}

test('R49 未知类型不进入事件，规格错误只能重试，旧结果不可复制', async () => {
  const f = fixture();
  const m = await f.mount(path, { product: product() });
  try {
    const v = m.mount() as unknown as Preview;
    await settle();
    f.handlers.set('GET /iot/model/list', () => reply([{ ...row(0), type:'3' }, { ...row(1), type: 7 }]));
    await v.showJson();
    assert.deepEqual(JSON.parse(v.json).events.map((e: Entity) => e.id), ['k0']);
    await openPreview(m.container);
    f.handlers.set('GET /iot/model/list', () => reply([{ ...row(0), specs: '{' }]));
    await v.showJson();
    await settle();
    assert.equal(v.json, '');
    assert.equal(buttons(m.container, f.s.t('iot.copyModel')).length, 0);
    f.handlers.set('GET /iot/model/list', () => reply([row(2)]));
    await press(m.container, f.s.t('app.retry'));
    assert.equal(JSON.parse(v.json).events[0].id, 'k2');
  } finally { m.unmount(); }
});

for (const failure of ['incomplete','foreign','malformed'] as const) {
  test('R49 物模型拒绝无效回包 ' + failure, async () => {
    const f = fixture();
    const m = await f.mount(path, { product: product() });
    try {
      const v = m.mount() as unknown as Preview;
      await settle();
      f.handlers.set('GET /iot/model/list', () => reply([{
        ...row(0), productId: failure === 'foreign' ? 10 : 9,
        specs: failure === 'malformed' ? 'null' : row(0).specs,
      }], { total: failure === 'incomplete' ? 103 : 1 }));
      await v.showJson();
      await settle();
      await openPreview(m.container);
      assert.ok(m.text().includes(f.s.t(failure === 'malformed' ? 'iot.modelSpecFailed' : 'iot.modelLoadFailed')));
      assert.equal(v.json, '');
      assert.equal(buttons(m.container, f.s.t('iot.copyModel')).length, 0);
    } finally { m.unmount(); }
  });
}

for (const change of ['product', 'permission', 'session', 'newer'] as const) {
  test('R49 物模型旧请求失效 ' + change, async () => {
    const f = fixture();
    const context = product(), gate = deferred<void>();
    const m = await f.mount(path, { product: context });
    try {
      const v = m.mount() as unknown as Preview;
      await settle();
      f.handlers.set('GET /iot/model/list', async () => { await gate.promise; return reply([row(0)]); });
      const old = v.showJson();
      await settle();
      f.handlers.set('GET /iot/model/list', () => reply([row(1)]));
      if (change === 'product') context.productId++;
      if (change === 'permission') f.s.user.permissions = [];
      if (change === 'session') f.s.user.epoch++;
      if (change === 'newer') await v.showJson();
      await settle();
      gate.resolve(); await old; await settle();
      if (change === 'newer') assert.equal(JSON.parse(v.json).functions[0].id, 'k1');
      else assert.equal(v.json, '');
    } finally { gate.resolve(); m.unmount(); }
  });
}

function video() {
  const f = fixture(['iot:video:list'], ['tenant']);
  for (const name of ['sip_gen_status', 'video_type', 'channel_type']) {
    f.handlers.set('GET /system/dict/data/type/' + name, () => reply([]));
  }
  return f;
}

test('R49 字典与通道列表错误彼此独立', async () => {
  const f = video(), gate = deferred<void>();
  f.handlers.set('GET /sip/channel/list', () => ({ body: { code: 500, msg: 'list issue' } }));
  f.handlers.set('GET /system/dict/data/type/sip_gen_status', async () => {
    await gate.promise;
    return { body: { code: 500, msg: 'dict issue' } };
  });
  const m = await f.mount('views/iot/sip/index.vue');
  try {
    m.mount(); await settle();
    assert.ok(m.text().includes('list issue'));
    gate.resolve(); await settle();
    assert.ok(m.text().includes('dict issue') && m.text().includes('list issue'));
    f.handlers.set('GET /sip/channel/list', () => reply([]));
    await press(m.container, f.s.t('admin.search'));
    assert.ok(m.text().includes('dict issue') && !m.text().includes('list issue'));
    f.handlers.set('GET /system/dict/data/type/sip_gen_status', () => reply([]));
    await press(m.container, f.s.t('app.retry'));
    assert.ok(!m.text().includes('dict issue'));
  } finally { gate.resolve(); m.unmount(); }
});

test('R49 媒体服务等待和错误不能显示空态', async () => {
  const f = video(), gate = deferred<void>();
  f.handlers.set('GET /sip/mediaserver/list', async () => {
    await gate.promise;
    return { body: {code: 500, msg: 'media issue'} };
  });
  const m = await f.mount('views/iot/sip/mediaServer.vue');
  try {
    m.mount(); await settle();
    const empty = () => all(m.container).some(n => n.props.description === f.s.t('sipUi.empty'));
    assert.equal(empty(), false);
    gate.resolve(); await settle();
    assert.ok(m.text().includes('media issue') && !empty());
    f.handlers.set('GET /sip/mediaserver/list', () => reply([]));
    await press(m.container, f.s.t('sipUi.refresh'));
    assert.ok(empty() && !m.text().includes('media issue'));
  } finally { gate.resolve(); m.unmount(); }
});

for (const [view, url] of [['index','/sip/channel/list'],['mediaServer','/sip/mediaserver/list']] as const) {
  for (const change of ['newer','permission','leave','session']) {
    test('R49 SIP 迟到读取 ' + view + ' ' + change, async () => {
      const f = video(), gate = deferred<void>();
      f.handlers.set('GET ' + url, async () => { await gate.promise; return reply([{id:1}]); });
      const m = await f.mount('views/iot/sip/' + view + '.vue');
      const v = m.mount() as unknown as { rows: Entity[]; load(): Promise<void> };
      try {
        await settle();
        f.handlers.set('GET ' + url, () => reply([{id:2}]));
        if (change === 'newer') await v.load();
        if (change === 'permission') f.s.user.permissions = [];
        if (change === 'session') f.s.user.epoch++;
        if (change === 'leave') m.unmount();
        await settle(); gate.resolve(); await settle();
        assert.deepEqual(v.rows.map(r => r.id), ['newer','session'].includes(change) ? [2] : []);
        assert.deepEqual(f.errors, []);
      } finally { gate.resolve(); if (change !== 'leave') m.unmount(); }
    });
  }
}
