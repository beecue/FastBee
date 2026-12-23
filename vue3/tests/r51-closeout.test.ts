import assert from 'node:assert/strict';
import { test } from 'node:test';
import { body, buttons, controlledDevice, fixture, reply, route } from './r09-fixture';
import { component, deferred, settle } from './r13-fixture';
import { sharedPermission, type DeviceContext } from '../src/core/iot-mqtt';
import type { Entity } from '../src/types/admin';

type Editor = { form: Entity; context: DeviceContext; active: string; save(): Promise<void>; load(): Promise<void> };
type SharePage = { phone: string; lookup(): Promise<void>; edit(row: Entity): Promise<void>; remove(row: Entity): Promise<void> };
const endpoint = '/iot/device';
const rights = '/iot/deviceUser/7/2';
const detail = (sip = false): Entity => ({
  ...controlledDevice, userId: 2, tenantId: 55, isOwner: null, deviceType: sip ? 3 : 1, transport: sip ? 'GB28181' : 'MQTT'
});
const owner = (deviceId = 7) => ({deviceId, userId: 2, isOwner: 1, perms: null});
const share = (perms: string | null) => ({deviceId: 7, userId: 2, isOwner: 0, perms});
const absent = () => ({body: {code: 200, msg: 'OK'}});
const denied = () => ({body: {code: 403, msg: 'denied'}});
const failed = () => ({body: {code: 500, msg: 'failed'}});
const models = (v: Editor) => (v.context.model.thingsModels as Entity[] ?? []).map(x => x.id);

async function setup(row: Entity, id = 7, userId = 2, tab = 'basic') {
  const f = fixture(['*:*:*'], ['tenant']);
  f.s.user.user = {userId, userName: 'operator'};
  await route(f, '/fixture?deviceId=' + id + '&activeName=' + tab);
  f.handlers.set('GET /iot/device/7', () => reply({...row}));
  f.handlers.set('GET /iot/device/12', () => reply({...row, deviceId: 12}));
  f.handlers.set('GET ' + rights, () => reply(owner()));
  f.handlers.set('GET /iot/deviceUser/12/2', () => reply(owner(12)));
  f.handlers.set('POST ' + endpoint, c => reply({...body(c), deviceId: 12, userId: 2, tenantId: 55, isOwner: null}));
  f.handlers.set('PUT ' + endpoint, () => reply(1));
  const m = await f.mount(await component('views/iot/device/device-edit.vue'));
  const start = async () => {const v = m.mount() as unknown as Editor; await settle(); return v;};
  const writes = () => f.calls.filter(c => c.method !== 'get').map(c => [c.method, c.url, body(c).deviceId]);
  const has = (k: string) => buttons(m.container, f.s.t(k)).some(b => !b.props.disabled);
  const live = () => f.clients.filter(c => !c.closed);
  return {...f, m, start, writes, has, live};
}

for (const sip of [false, true]) {
  const kind = sip ? 'SIP' : '普通';
  for (const marker of ['null', 'missing', 'explicit']) {
    test('R51 ' + kind + '所有者空权限串加载并只更新 7 ' + marker, async () => {
      const row = detail(sip);
      if (marker === 'missing') delete row.isOwner;
      if (marker === 'explicit') row.isOwner = 1;
      const f = await setup(row);
      try {
        const v = await f.start();
        assert.equal(f.has('app.save'), true);
        assert.equal(f.live().length, sip ? 0 : 1);
        assert.deepEqual(models(v), sip ? [] : ['temperature', 'enabled', 'mode']);
        assert.equal(sharedPermission(f.s, v.context.device, 'timer'), true);
        await v.save();
        assert.deepEqual(f.writes(), [['put', endpoint, 7]]);
        assert.equal(body(f.calls.find(c => c.method === 'put')).isOwner, row.isOwner);
        assert.equal(f.calls.filter(c => c.url === rights).length, marker === 'explicit' ? 0 : 2);
        assert.equal(f.has('app.save'), true);
        assert.equal(f.live().length, sip ? 0 : 1);
      } finally { f.m.unmount(); }
    });
  }

  for (const retry of [false, true]) {
    test('R51 ' + kind + '新增关系回读 ' + (retry ? '失败只重读 12' : '成功只更新 12'), async () => {
      const row = detail(sip), f = await setup(row, 0);
      try {
        const relation = '/iot/deviceUser/12/2';
        const expectedReads = ['/iot/device/12', relation];
        const readsSince = (start: number) => f.calls.slice(start)
          .filter(c => c.method === 'get' && typeof c.url === 'string' && /^\/iot\/(device|deviceUser)\/\d+/.test(c.url))
          .map(c => c.url);
        if (retry) f.handlers.set('GET ' + relation, failed);
        const v = await f.start();
        Object.assign(v.form, {...row, deviceId: 0});
        // 新增回执只确认 ID。保存后刷新、手动重试分别核对一次详情和当前用户关系。
        const createStart = f.calls.length;
        await v.save(); await settle();
        assert.deepEqual(f.writes(), [['post', endpoint, 0]]);
        assert.deepEqual(readsSince(createStart), expectedReads);
        if (retry) {
          assert.equal(f.has('app.retry'), true);
          assert.equal(f.has('app.save'), false);
          const retryStart = f.calls.length;
          await v.save(); await settle();
          assert.equal(f.writes().length, 1);
          assert.equal(f.calls.length, retryStart);
          f.handlers.set('GET ' + relation, () => reply(owner(12)));
          await v.load(); await settle();
          assert.deepEqual(readsSince(retryStart), expectedReads);
          assert.deepEqual(f.writes(), [['post', endpoint, 0]]);
        }
        assert.equal(v.form.deviceId, 12);
        assert.equal(f.has('app.save'), true);
        await v.save();
        assert.deepEqual(f.writes(), [['post', endpoint, 0], ['put', endpoint, 12]]);
        assert.equal(f.live().length, sip ? 0 : 1);
      } finally { f.m.unmount(); }
    });
  }

  for (const marker of ['null', 'missing', 'zero']) {
    for (const perms of [null, '', 'temperature,log']) {
      test('R51 ' + kind + '分享只使用当前关系 ' + marker + ' ' + JSON.stringify(perms), async () => {
        const row = {...detail(sip), userId: 42, userPerms: ['timer', 'mode']} as Entity;
        if (marker === 'zero') row.isOwner = 0;
        if (marker === 'missing') delete row.isOwner;
        const f = await setup(row, 7, 2, 'deviceTimer');
        f.handlers.set('GET ' + rights, () => reply(share(perms)));
        try {
          const v = await f.start();
          assert.equal(v.form.deviceId, 7);
          assert.equal(v.active, 'basic');
          assert.deepEqual(v.form.userPerms, perms ? ['temperature', 'log'] : []);
          assert.deepEqual(models(v), !sip && perms ? ['temperature'] : []);
          assert.equal(sharedPermission(f.s, v.context.device, 'mode'), false);
          assert.equal(sharedPermission(f.s, v.context.device, 'log'), !!perms);
          assert.equal(f.live().length, sip ? 0 : 1);
          assert.ok(!f.calls.some(c => c.url === '/iot/job/list'));
        } finally { f.m.unmount(); }
      });
    }
  }
}

for (const scope of ['tenant', 'device', 'global', 'admin'] as const) {
  test('R51 无个人行的可见用户保留详情且不能管理分享或控制 ' + scope, async () => {
    const row = {...detail(), userId: scope === 'device' ? 2 : 42, tenantId: scope === 'tenant' ? 2 : 55};
    const uid = scope === 'admin' ? 1 : 2;
    const f = await setup(row, 7, uid, 'deviceUser');
    if (scope === 'global') Object.assign(f.s.user.user!, {roles: [{dataScope: '1'}]});
    f.handlers.set('GET /iot/deviceUser/7/' + uid, absent);
    try {
      const v = await f.start();
      assert.equal(v.form.deviceId, 7);
      assert.equal(v.active, 'deviceUser');
      assert.equal(f.has('iot.share'), false);
      assert.deepEqual(models(v), ['temperature', 'enabled', 'mode']);
      assert.equal(sharedPermission(f.s, v.context.device, 'temperature'), false);
      assert.equal(sharedPermission(f.s, v.context.device, 'monitor'), false);
      assert.equal(f.calls.some(c => c.url === '/iot/deviceUser/list'), true);
    } finally { f.m.unmount(); }
  });
}

for (const issue of ['absent', 'role-name', 'null', 'empty', 'mismatch-device', 'mismatch-user', 'absent-user', 'absent-device',
  'invalid-owner', 'missing-marker', 'deleted', 'bad-perms', 'no-perms', 'denied', 'error', 'conflict', 'unknown-flag', 'wrong-owner']) {
  test('R51 不能确认关系时拒绝直接写入和订阅 ' + issue, async () => {
    const row: Entity = {...detail(), userId: ['absent','role-name','wrong-owner','conflict','no-perms'].includes(issue) ? 42 : 2, tenantId: issue === 'absent' || issue === 'role-name' ? 55 : 2};
    if (issue === 'conflict') row.isOwner = 0;
    if (issue === 'unknown-flag') row.isOwner = false;
    if (issue === 'wrong-owner') row.isOwner = 1;
    const f = await setup(row);
    const rel: Entity = {...owner()};
    if (issue === 'role-name') f.s.user.roles = ['admin'];
    if (issue === 'mismatch-device') rel.deviceId = 12;
    if (issue === 'mismatch-user') rel.userId = 3;
    if (issue === 'absent-user') delete rel.userId;
    if (issue === 'absent-device') delete rel.deviceId;
    if (issue === 'missing-marker') delete rel.isOwner;
    if (issue === 'invalid-owner') rel.isOwner = 2;
    if (issue === 'deleted') rel.delFlag = '2';
    if (issue === 'bad-perms') rel.perms = {};
    if (issue === 'no-perms') {rel.isOwner = 0; delete rel.perms;}
    f.handlers.set('GET ' + rights, () => {
      if (issue === 'absent' || issue === 'role-name') return absent();
      if (issue === 'null') return reply(null);
      if (issue === 'empty') return reply({});
      if (issue === 'denied') return denied();
      if (issue === 'error') return failed();
      return reply(rel);
    });
    try {
      const v = await f.start();
      assert.equal(f.has('app.save'), false);
      Object.assign(v.form, {...detail(), deviceId: 7});
      await v.save();
      assert.deepEqual(f.writes(), []);
      assert.equal(f.live().length, 0);
      assert.equal(f.calls.some(c => c.url === '/iot/model/cache/9'), false);
    } finally { f.m.unmount(); }
  });
}

for (const change of ['target', 'epoch', 'user', 'revoke', 'leave']) {
  test('R51 所有者关系迟到不能恢复失效页面 ' + change, async () => {
    const f = await setup(detail()), gate = deferred<void>();
    f.handlers.set('GET ' + rights, async () => {await gate.promise; return reply(owner());});
    f.handlers.set('GET /iot/device/8', () => reply({...detail(), deviceId: 8, userId: 42}));
    f.handlers.set('GET /iot/deviceUser/8/2', () => reply({...share('temperature'), deviceId: 8}));
    f.handlers.set('GET /iot/deviceUser/7/3', () => reply({...share('log'), userId: 3}));
    let unmounted = false;
    try {
      const v = await f.start();
      assert.equal(f.has('app.save'), false);
      if (change === 'target') await f.router.push('/fixture?deviceId=8');
      if (change === 'user' || change === 'epoch') {
        f.s.user.user = {userId: 3, userName: 'next'};
        if (change === 'epoch') f.s.user.epoch++;
      }
      if (change === 'revoke') f.s.user.permissions = ['iot:device:add', 'iot:device:edit'];
      if (change === 'leave') {f.m.unmount(); unmounted = true;}
      await settle(); gate.resolve(); await settle();
      if (change === 'target' || change === 'epoch' || change === 'user') {
        assert.equal(v.form.deviceId, change === 'target' ? 8 : 7);
        assert.equal(sharedPermission(f.s, v.context.device, 'timer'), false);
        assert.deepEqual(models(v), change === 'target' ? ['temperature'] : []);
        assert.equal(f.live().length, 1);
      } else {
        await v.save();
        assert.equal(f.live().length, 0);
      }
      assert.deepEqual(f.writes(), []);
    } finally {gate.resolve(); if (!unmounted) f.m.unmount();}
  });
}

test('R51 保存后关系发生变化，重读失败不能沿用旧的所有者身份', async () => {
  const f = await setup(detail());
  try {
    const v = await f.start();
    assert.equal(f.has('app.save'), true);
    f.handlers.set('GET ' + rights, failed);
    await v.save(); await settle();
    assert.equal(f.has('app.retry'), true);
    assert.equal(f.has('app.save'), false);
    assert.equal(f.live().length, 0);
    await v.save();
    f.handlers.set('GET /iot/device/7', () => reply({...detail(), userId: 42}));
    f.handlers.set('GET ' + rights, () => reply(share('temperature')));
    await v.load(); await settle();
    assert.deepEqual(f.writes(), [['put', endpoint, 7]]);
    assert.deepEqual(models(v), ['temperature']);
    assert.equal(sharedPermission(f.s, v.context.device, 'timer'), false);
  } finally { f.m.unmount(); }
});

for (const subject of ['owner', 'shared', 'no-share', 'missing', 'invalid', 'null', 'read']) {
  test('R51 分享管理校验所有者和操作权限 ' + subject, async () => {
    const f = fixture(subject === 'no-share' ? ['iot:device:list','iot:device:query','iot:device:edit','iot:device:remove'] :
      subject === 'read' ? ['iot:device:list','iot:device:query','iot:device:share'] : ['*:*:*']);
    const device = f.context.device, row = {deviceId: 7, userId: 3, isOwner: 0, perms: 'log'};
    if (subject === 'missing') delete device.isOwner;
    if (subject === 'invalid') device.isOwner = 2;
    if (subject === 'null') device.isOwner = null;
    if (subject === 'shared') {device.isOwner = 0; device.userPerms = ['log','share'];}
    f.handlers.set('GET /iot/deviceUser/7/3', () => reply(row));
    f.handlers.set('GET /iot/deviceUser/shareUser', () => reply({userId: 4}));
    f.handlers.set('DELETE /iot/deviceUser', () => reply(1));
    const m = await f.mount(await component('views/iot/device/device-user.vue'));
    try {
      const v = m.mount() as unknown as SharePage; await settle();
      v.phone = 'synthetic';
      await v.lookup(); await v.edit(row); await v.remove(row); await settle();
      const urls = f.calls.map(c => c.method + ' ' + c.url);
      assert.equal(urls.includes('get /iot/deviceUser/shareUser'), ['owner','read'].includes(subject));
      assert.equal(urls.includes('get /iot/deviceUser/7/3'), subject === 'owner');
      assert.equal(urls.includes('delete /iot/deviceUser'), subject === 'owner');
      assert.equal(sharedPermission(f.s, device, 'mode'), ['owner','read','no-share'].includes(subject));
    } finally {m.unmount();}
  });
}

for (const issue of ['wrong-device', 'wrong-user', 'owner', 'other-row', 'unknown-flag', 'missing', 'ok']) {
  test('R51 分享成员详情和写入对象一致 ' + issue, async () => {
    const f = fixture(), row: Entity = {deviceId: 7, userId: 3, isOwner: 0, perms: 'log'};
    if (issue === 'other-row') row.deviceId = 8;
    if (issue === 'unknown-flag') row.isOwner = null;
    const returned: Entity = {...row};
    if (issue === 'wrong-device') returned.deviceId = 8;
    if (issue === 'wrong-user') returned.userId = 12;
    if (issue === 'owner') returned.isOwner = 1;
    f.handlers.set('GET /iot/deviceUser/7/3', () => issue === 'missing' ? absent() : reply(returned));
    f.handlers.set('PUT /iot/deviceUser', () => reply(1));
    f.handlers.set('DELETE /iot/deviceUser', () => reply(1));
    const m = await f.mount(await component('views/iot/device/device-user.vue'));
    try {
      const v = m.mount() as unknown as SharePage & { save(): Promise<void> }; await settle();
      await v.edit(row); await v.save();
      if (issue === 'other-row' || issue === 'unknown-flag') await v.remove(row);
      assert.deepEqual(f.calls.filter(c => c.method !== 'get').map(c => [c.method, body(c).deviceId, body(c).userId]),
        issue === 'ok' ? [['put', 7, 3]] : []);
    } finally {m.unmount();}
  });
}

test('R51 详情关系与非空的用户归属不一致时保留拒绝', async () => {
  const f = await setup({...detail(), userId: 41});
  try {
    const v = await f.start();
    assert.equal(f.has('app.save'), false);
    assert.equal(f.has('app.retry'), true);
    await v.save();
    assert.deepEqual(f.writes(), []);
  } finally {f.m.unmount();}
});
