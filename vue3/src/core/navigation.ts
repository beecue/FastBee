import type {RouteLocationNormalized,Router} from 'vue-router';
import type {BackendMenu,MenuEntry} from '../types';
import {hasAnyPermission,hasAnyRole,safeExternal,safeRedirect} from '../utils/security';
/** 每次使用当前权限与实际路由，避免菜单尚未重载时保留已撤权入口。 */
export function allowedRoute(route:ReturnType<Router['resolve']>|RouteLocationNormalized,roles:string[],permissions:string[]){
 const allowed = (item: Pick<BackendMenu,'roles'|'permissions'>) =>
   hasAnyRole(roles,item.roles??[]) && hasAnyPermission(permissions,item.permissions??[]);
 // 共享目录允许任一完整来源链；具体页面必须满足本身及其全部原始父菜单约束。
 return route.matched.length > 0 && route.matched.every(({meta}) => {
   const branches = meta.menuBranches as Pick<BackendMenu,'roles'|'permissions'>[][] | undefined;
   if (branches) return branches.some(chain => chain.every(allowed));
   const parents = meta.menuParents as Pick<BackendMenu,'roles'|'permissions'>[] | undefined;
   return allowed(meta) && (!parents || parents.every(allowed));
 });
}
// 同一路径可能由多个后端目录分批返回。逐层合并副本，保留原菜单顺序和全部可见叶子。
function mergeEntries(items: MenuEntry[]): MenuEntry[] {
  const unique = new Map<string, MenuEntry>();
  for (const item of items) {
    const previous = unique.get(item.path);
    if (!previous) {
      unique.set(item.path, item);
      continue;
    }
    const preferred = previous.titleKey && item.title ? item : previous;
    const children = mergeEntries([...(previous.children ?? []), ...(item.children ?? [])]);
    unique.set(item.path, { ...preferred, children });
  }
  return [...unique.values()];
}
export function visibleNavigation(entries:MenuEntry[],router:Router,roles:string[],permissions:string[],directoryTitles?:Record<string,string>):MenuEntry[]{
 const visible = entries.flatMap(item=>{
  if(safeRedirect(item.path,'')!==item.path)return [];
  const resolved=router.resolve(item.path);if(!allowedRoute(resolved,roles,permissions))return [];
  const children=visibleNavigation(item.children??[],router,roles,permissions,directoryTitles);
  if(item.children?.length&&!children.length)return [];
  const external=safeExternal(item.external);
  if(item.external&&!external)return [];
  // 后端顶层包装共用 /，展示时按子项定位，避免多个顶栏或侧栏项共用同一索引。
  if (resolved.path==='/' && children.length) return children;
  const title = children.length ? directoryTitles?.[resolved.path] : undefined;
  return [{...item, ...(title ? { title } : {}), external, children}];
 });
 return mergeEntries(visible);
}
export function activeGroup(entries:MenuEntry[],router:Router,route:RouteLocationNormalized){
 const target=typeof route.meta.activeMenu==='string'?safeRedirect(route.meta.activeMenu,route.path):route.path;
 const contains=(item:MenuEntry):boolean=>{const path=router.resolve(item.path).path;return target===path||path!=='/'&&target.startsWith(path.replace(/\/$/,'')+'/')||!!item.children?.some(contains);};
 return entries.find(contains)?.path;
}
