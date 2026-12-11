import type { Component } from 'vue';
import type { RouteComponent, Router, RouteRecordRaw } from 'vue-router';
import type { BackendMenu, MenuEntry } from '../types';
import { hasAnyPermission, hasAnyRole, safeExternal } from '../utils/security';
export interface ViewRegistry { [key: string]: RouteComponent | (() => Promise<Component>); }
export function createDynamicRoutes(router: Router, views: ViewRegistry, layout: RouteComponent, parent: RouteComponent, external: RouteComponent) {
  let removers: Array<() => void> = [];
  function clear() { removers.reverse().forEach(remove => remove()); removers = []; }
  function install(source: BackendMenu[], roles: string[], permissions: string[]) {
    clear();
    const deferred: string[] = [];
    const build = (nodes: BackendMenu[], prefix: string): { routes: RouteRecordRaw[]; menus: MenuEntry[] } => {
      const routes: RouteRecordRaw[] = [], menus: MenuEntry[] = [];
      for (const node of nodes) {
        if (!hasAnyRole(roles, node.roles ?? []) || !hasAnyPermission(permissions, node.permissions ?? [])) continue;
        const link = safeExternal(node.meta?.link) ?? safeExternal(node.path);
        const path = link ? '/external/' + encodeURIComponent(node.name ?? node.path) : (node.path.startsWith('/') ? node.path : (prefix + '/' + node.path)).replace(/\/+/g, '/');
        const nested = build(node.children ?? [], path);
        if (node.children?.length && !nested.routes.length && !nested.menus.length) { deferred.push(path); continue; }
        const componentName = (node.component ?? '').replace(/^\/|\.vue$/g, '');
        const component = componentName === 'Layout' ? layout : componentName === 'ParentView' ? parent : componentName === 'InnerLink' || link ? external : views[componentName];
        // 未迁移视图不伪装为空白业务页；保留路径供P3逐项核销。
        if ((!component && !nested.routes.length) || (componentName !== 'Layout' && componentName !== 'ParentView' && !component && !link)) { deferred.push(path); continue; }
        let query: Record<string, string> | undefined;
        try { const value: unknown = JSON.parse(node.query ?? '{}'); if (typeof value === 'object' && value !== null && !Array.isArray(value)) query = Object.fromEntries(Object.entries(value).map(([k,v]) => [k,String(v)])); } catch { /* 错误菜单查询不影响其他菜单。 */ }
        const meta = { ...node.meta, business: true, external: link, menuQuery: query, permissions: node.permissions, roles: node.roles, noCache: node.meta?.noCache };
        const known = router.getRoutes().some(route => route.path === path);
        if (!known) routes.push({ path, name: 'menu:' + path, component: component ?? parent, meta, children: nested.routes, redirect: !link && node.redirect && node.redirect !== 'noRedirect' ? node.redirect : undefined } as RouteRecordRaw);
        if (!node.hidden) menus.push({ path: query ? path + '?' + new URLSearchParams(query).toString() : path, title: node.meta?.title ?? node.name ?? node.path, icon: node.meta?.icon, external: componentName === 'InnerLink' ? undefined : link, children: nested.menus });
      }
      return { routes, menus };
    };
    const result = build(source, '');
    for (const route of result.routes) removers.push(router.addRoute(route));
    return { entries: result.menus, deferred };
  }
  return { clear, install };
}
export type DynamicRoutes = ReturnType<typeof createDynamicRoutes>;
