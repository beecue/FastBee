import { test } from 'node:test';
import assert from 'node:assert/strict';
import { harness } from './harness';
import { visibleNavigation } from '../src/core/navigation';
import type { BackendMenu } from '../src/types';

test('R14 OPT-24 多组同路径目录经侧栏过滤后仍保留所有可见子项，每个索引唯一', async () => {
  const menus: BackendMenu[] = ['left','right','right'].map(path => ({
    path: '/reports', component: 'Layout', children: [
      { path: 'day', component: 'ParentView', children: [{ path, component: 'fixture/index' }] },
    ],
  }));
  const { router, s } = harness({ token: 'controlled', menus });
  await router.push('/index');
  const before = JSON.stringify(s.menus.entries);
  const entries = visibleNavigation(s.menus.entries, router, s.user.roles, s.user.permissions);
  assert.equal(entries.length, 1);
  assert.equal(entries[0]!.children?.length, 1);
  assert.deepEqual(entries[0]!.children![0]!.children?.map(child => child.path),
    ['/reports/day/left', '/reports/day/right']);
  assert.equal(JSON.stringify(s.menus.entries), before);
});

test('R14 OPT-24 根包装权限不得污染其他根菜单，撤销父权限时导航与直达同时拒绝', async () => {
  const menus: BackendMenu[] = ['a','b'].map(path => ({
    path: '/', component: 'Layout', permissions: ['group:' + path], children: [
      { path, component: 'fixture/index', permissions: ['read'], roles: ['viewer'] },
    ],
  }));
  const { router, s } = harness({ token: 'controlled', menus, roles: ['viewer'], permissions: ['group:a','group:b','read'] });
  await router.push('/a');
  assert.equal(router.currentRoute.value.name, 'menu:/a');
  s.user.permissions = ['group:b','read'];
  const entries = visibleNavigation(s.menus.entries, router, s.user.roles, s.user.permissions);
  assert.deepEqual(entries.map(item => item.path), ['/b']);
  await router.push('/b');
  assert.equal(router.currentRoute.value.name, 'menu:/b');
  await router.push('/a');
  assert.equal(router.currentRoute.value.path, '/401');
  s.user.roles = [];
  await router.push('/b');
  assert.equal(router.currentRoute.value.path, '/401');
  assert.equal(visibleNavigation(s.menus.entries, router, s.user.roles, s.user.permissions).length, 0);
});
