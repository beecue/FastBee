import axios from 'axios';
import type { RouteLocationNormalized, Router } from 'vue-router';
import type { Services } from '../core/services';
import { allowedRoute } from '../core/navigation';
import { safeRedirect } from '../utils/security';
const PUBLIC = ['/login', '/register', '/auth-redirect', '/bind'];
const callbackKeys = ['loginId', 'errorId', 'bindId'] as const;
function callbackKey(route: RouteLocationNormalized) {
  return PUBLIC.includes(route.path) ? callbackKeys.find(key => route.query[key] !== undefined) : undefined;
}

// 只续接本次守卫拦下、尚未执行的回跳。标识只从原导航取，不能从恢复页的 redirect 注入。
export function pendingCallback(from: RouteLocationNormalized | undefined, epoch: number) {
  if (!from || from.meta.pendingAuthEpoch !== epoch) return;
  const key = callbackKey(from);
  if (key) return { path: from.path, query: { [key]: from.query[key], redirect: safeRedirect(from.query.redirect) } };
}

export function installGuards(router: Router, services: Services) {
  const { user } = services;
  // 新导航可在旧导航结束前开始。仅允许当前目标结束进度。
  let pending: RouteLocationNormalized | undefined;
  function finish(to: RouteLocationNormalized) {
    if (pending !== to) return;
    pending = undefined;
    services.tags.navigating = false;
  }
  router.onError((_error, to) => finish(to));
  router.beforeEach(async to => {
    pending = to;
    services.tags.navigating = true;
    if (!user.token) return PUBLIC.includes(to.path) ? true : { path: '/login', query: { redirect: safeRedirect(to.fullPath) } };
    const passwordPage = to.path === '/change-password';
    const redirect = safeRedirect(PUBLIC.includes(to.path) || passwordPage ? to.query.redirect : to.fullPath);
    // 本地标记可过时，只有当前会话收到的强制改密要求可直接分流。
    if (user.passwordRequiredByServer) return passwordPage ? true : { path: '/change-password', query: { redirect } };
    // 恢复页由用户主动重试。重新进入守卫时不能立即重复读取失败的用户信息。
    if (to.path === '/session-error' && !user.ready) return true;
    const epoch = user.epoch;
    try {
      await services.ensureInfo(undefined, redirect);
      if (epoch !== user.epoch) return false;
      if (user.needChangePwd) return passwordPage ? true : { path: '/change-password', query: { redirect } };
      if (passwordPage) return redirect;
      if (PUBLIC.includes(to.path)) {
        return callbackKey(to) || to.path === '/auth-redirect' || to.path === '/bind' ? true : redirect;
      }
      if (to.path === '/session-error') return true;
      const needsResolve = !user.menusReady;
      await services.ensureMenus();
      if (needsResolve) return { path: to.path, query: to.query, hash: to.hash, replace: true };
      if (!allowedRoute(to, user.roles, user.permissions)) return '/401';
      return true;
    } catch (error) {
      if (!user.token) return { path: '/login', query: { redirect } };
      if (epoch !== user.epoch || axios.isCancel(error)) return false;
      // 用户/菜单临时不可用不等于凭据失效，展示可重试入口并保留token。
      if (to.path === '/session-error') return true;
      if (callbackKey(to)) to.meta.pendingAuthEpoch = epoch;
      return { path: '/session-error', query: { redirect } };
    }
  });
  router.afterEach((to, _from, failure) => {
    finish(to);
    if (!failure && user.ready && !user.needChangePwd) services.tags.add(to);
  });
}
