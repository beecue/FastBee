import axios from 'axios';
import type { Router } from 'vue-router';
import type { Services } from '../core/services';
import { safeRedirect, hasAnyPermission, hasAnyRole } from '../utils/security';
const PUBLIC = ['/login', '/register', '/auth-redirect', '/bind'];
export function installGuards(router: Router, services: Services) {
  const { user } = services;
  router.beforeEach(async to => {
    if (!user.token) return PUBLIC.includes(to.path) ? true : { path: '/login', query: { redirect: safeRedirect(to.fullPath) } };
    // 回调登录可能切换用户，留给真实认证入口处理。
    if (['/auth-redirect', '/bind'].includes(to.path) || (to.path === '/login' && (to.query.loginId || to.query.bindId || to.query.errorId))) return true;
    try {
      await services.ensureInfo();
      if (user.needChangePwd) return to.path === '/change-password' ? true : { path: '/change-password', query: { redirect: safeRedirect(to.fullPath) } };
      if (to.path === '/change-password') return safeRedirect(to.query.redirect);
      if (PUBLIC.includes(to.path)) return safeRedirect(to.query.redirect);
      if (to.path === '/session-error') return true;
      const needsResolve = !user.menusReady;
      await services.ensureMenus();
      if (needsResolve) return { path: to.path, query: to.query, hash: to.hash, replace: true };
      const permissions = to.meta.permissions as string[] | undefined, roles = to.meta.roles as string[] | undefined;
      if (!hasAnyPermission(user.permissions, permissions ?? []) || !hasAnyRole(user.roles, roles ?? [])) return '/401';
      return true;
    } catch (error) {
      if (!user.token) return { path: '/login', query: { redirect: safeRedirect(to.fullPath) } };
      if (axios.isCancel(error)) return false;
      // 用户/菜单临时不可用不等于凭据失效，展示可重试入口并保留token。
      if (to.path === '/session-error') return true;
      return { path: '/session-error', query: { redirect: safeRedirect(to.fullPath) } };
    }
  });
  router.afterEach(to => { if (user.ready && !user.needChangePwd) services.tags.add(to); });
}
