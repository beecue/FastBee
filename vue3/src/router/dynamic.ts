import type { Component } from 'vue';
import type { RouteLocationNormalized, RouteComponent, Router, RouteRecordName, RouteRecordRaw } from 'vue-router';
import type { BackendMenu, MenuEntry } from '../types';
import { IOT_GROUP } from '../core/navigation';
import { hasAnyPermission, hasAnyRole, safeExternal } from '../utils/security';
type MenuAccess = Pick<BackendMenu, 'permissions' | 'roles'>;
export interface ViewRegistry { [key: string]: RouteComponent | (() => Promise<Component>); }
// 后端旧菜单可能不带 permissions，AI 页仍须同时满足原约束与页面权限。
const aiPermissions = new Map([
  ['ai/chat/index', 'ai:chat:add'], ['ai/chatRecord/index', 'ai:chatRecord:list'],
  ['ai/modelService/index', 'ai:model:list'],
]);

export function createDynamicRoutes(router: Router, views: ViewRegistry, layout: RouteComponent, parent: RouteComponent, external: RouteComponent) {
  let removers: Array<() => void> = [];
  function clear() { removers.reverse().forEach(remove => remove()); removers = []; }
  function install(source: BackendMenu[], roles: string[], permissions: string[]) {
    clear();
    const deferred: string[] = [];
    // 已登记的叶子占用路径，只有布局和 ParentView 可以继续接收子路由。
    const registered = new Map<string, RouteRecordName | undefined>();
    for (const route of router.getRoutes()) {
      const view = route.components?.default;
      registered.set(route.path, view === layout || view === parent ? route.name : undefined);
    }
    const branches = new Map<string, MenuAccess[][]>();
    const build = (nodes: BackendMenu[], prefix: string, ancestors: MenuAccess[] = [], directoryTitles: Record<string, string> = {}): { routes: RouteRecordRaw[]; menus: MenuEntry[] } => {
      const routes: RouteRecordRaw[] = [], menus: MenuEntry[] = [];
      for (const original of nodes) {
        let node = original;
        if (!hasAnyRole(roles, node.roles ?? []) || !hasAnyPermission(permissions, node.permissions ?? [])) continue;
        const required = aiPermissions.get((node.component ?? '').replace(/^\/|\.vue$/g, ''));
        if (required) {
          if (!hasAnyPermission(permissions, [required])) continue;
          node = { ...node, permissions: [required] };
        }
        const link = safeExternal(node.meta?.link) ?? safeExternal(node.path);
        const path = link ? '/external/' + encodeURIComponent(node.name ?? node.path) : (node.path.startsWith('/') ? node.path : (prefix + '/' + node.path)).replace(/\/+/g, '/');
        const constraints = node.roles?.length || node.permissions?.length
          ? [...ancestors, { roles: node.roles, permissions: node.permissions }] : ancestors;
        // 同路径目录共用路由记录，标题归属随实际子菜单保留。根包装不增加面包屑。
        const title = node.meta?.title ?? node.name ?? node.path;
        const titles = node.children?.length && path !== '/' ? { ...directoryTitles, [path]: title } : directoryTitles;
        // 新一级目录只改变展示层级。原 /iot、/system 等地址和整条授权链都要保留。
        const childPrefix = path === IOT_GROUP && node.component === 'Layout' ? '' : path;
        const nested = build(node.children ?? [], childPrefix, constraints, titles);
        if (node.children?.length && !nested.routes.length && !nested.menus.length) { deferred.push(path); continue; }
        const componentName = (node.component ?? '').replace(/^\/|\.vue$/g, '');
        const component = componentName === 'Layout' ? layout : componentName === 'ParentView' ? parent : componentName === 'InnerLink' || link ? external : views[componentName];
        // 未迁移视图不伪装为空白业务页；保留路径供P3逐项核销。
        if ((!component && !nested.routes.length) || (componentName !== 'Layout' && componentName !== 'ParentView' && !component && !link)) { deferred.push(path); continue; }
        let query: Record<string, string> | undefined;
        try { const value: unknown = JSON.parse(node.query ?? '{}'); if (typeof value === 'object' && value !== null && !Array.isArray(value)) query = Object.fromEntries(Object.entries(value).map(([k,v]) => [k,String(v)])); } catch { /* 错误菜单查询不影响其他菜单。 */ }
        // 同路径目录只注册一次，收集每一条来源链。叶子仍只继承自己的祖先约束。
        let menuBranches: MenuAccess[][] | undefined;
        if (nested.routes.length && (componentName === 'Layout' || componentName === 'ParentView')) {
          menuBranches = branches.get(path) ?? [];
          menuBranches.push(constraints);
          branches.set(path, menuBranches);
        }
        const meta = { ...node.meta, business: true, directoryTitles, menuBranches, menuParents: ancestors, external: link, menuQuery: query, permissions: node.permissions, roles: node.roles, noCache: node.meta?.noCache };
        const name = 'menu:' + path;
        if (!registered.has(path) && router.hasRoute(name)) { deferred.push(path); continue; }
        const props = componentName === 'ParentView' ? (route: RouteLocationNormalized) => ({ route }) : false;
        routes.push({ path, name, props, component: component ?? parent, meta, children: nested.routes, redirect: !link && node.redirect && node.redirect !== 'noRedirect' ? node.redirect : undefined } as RouteRecordRaw);
        // 角色可能只有目录或隐藏详情的授权。保留路由，但不把空目录当成可点击页面。
        const emptyDirectory = !link && !nested.menus.length && (componentName === 'Layout' || componentName === 'ParentView');
        if (!node.hidden && !emptyDirectory) {
          const order = node.orderNum == null || String(node.orderNum).trim() === '' ? NaN : Number(node.orderNum);
          menus.push({
            path: query && Object.keys(query).length ? path + '?' + new URLSearchParams(query).toString() : path,
            title, icon: node.meta?.icon, orderNum: Number.isSafeInteger(order) ? order : undefined,
            external: componentName === 'InnerLink' ? undefined : link, children: nested.menus,
          });
        }
      }
      return { routes, menus };
    };
    // 每次只登记一层。已有布局仍接收新子项，不替换基础壳或前一个同根菜单。
    function register(routes: RouteRecordRaw[], owner?: RouteRecordName) {
      for (const route of routes) {
        const { children, ...record } = route;
        const { path, component, name } = record;
        const directory = component === layout || component === parent;
        if (!registered.has(path)) {
          const single = record as RouteRecordRaw;
          removers.push(owner ? router.addRoute(owner, single) : router.addRoute(single));
          registered.set(path, directory ? name : undefined);
          if (name && children?.length) register(children, name);
          continue;
        }
        const parentName = registered.get(path);
        if (children?.length && directory && parentName) register(children, parentName);
      }
    }
    const result = build(source, '');
    register(result.routes);
    return { entries: result.menus, deferred };
  }
  return { clear, install };
}
export type DynamicRoutes = ReturnType<typeof createDynamicRoutes>;
