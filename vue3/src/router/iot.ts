import type { RouteComponent, RouteRecordRaw } from 'vue-router';
import type { ViewRegistry } from './dynamic';

/** 新增权限只属于隐藏编辑入口，/iot 布局还承载后端分配的列表菜单。 */
export function createIotRoutes(layout: RouteComponent, views: ViewRegistry): RouteRecordRaw[] {
  const definitions = [
    { path: 'product-edit', view: 'iot/product/product-edit', name: 'ProductEdit', titleKey: 'iot.title.product', activeMenu: '/iot/product/list' },
    { path: 'device-edit', view: 'iot/device/device-edit', name: 'DeviceEdit', titleKey: 'iot.title.device', activeMenu: '/iot/device/list' },
  ];
  const children = definitions.filter(row => views[row.view]).map(row => ({
    path: row.path, name: row.name, component: views[row.view] as RouteComponent,
    meta: { business: true, permissions: ['iot:device:add'], titleKey: row.titleKey, activeMenu: row.activeMenu, noCache: true },
  }));
  return children.length ? [{ path: '/iot', component: layout, meta: { business: true }, children }] : [];
}
