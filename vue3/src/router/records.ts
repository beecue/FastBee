import type { RouteComponent, RouteRecordRaw } from 'vue-router';
import { createAdminRoutes } from './admin';
import { createIotRoutes } from './iot';
import type { ViewRegistry } from './dynamic';
export interface PageComponents { admin?: ViewRegistry; bigScreen: RouteComponent; layout: RouteComponent; login: RouteComponent; register: RouteComponent; password: RouteComponent; home: RouteComponent; profile: RouteComponent; error: RouteComponent; redirect: RouteComponent; }
export function createBaseRoutes(c: PageComponents): RouteRecordRaw[] {
  // addRoute 通过父名称挂接子路由，基础布局只创建一次。
  const directories = [...createAdminRoutes(c.layout,c.admin??{}), ...createIotRoutes(c.layout,c.admin??{})];
  return [
    { path: '/login', name: 'Login', component: c.login },
    { path: '/auth-redirect', component: c.login }, { path: '/bind', component: c.login },
    { path: '/register', name: 'Register', component: c.register },
    { path: '/bigScreen', sensitive: true, name: 'BigScreen', component: c.bigScreen,
      meta: { business: true, bigScreen: true, hidden: true, noTag: true, titleKey: 'screen.title' } },
    { path: '/change-password', name: 'ChangePassword', component: c.password },
    { path: '/', name: 'RootLayout', component: c.layout, redirect: '/index', meta: { business: true }, children: [
      { path: 'index', name: 'Index', component: c.home, meta: { titleKey: 'app.home', business: true, affix: true } },
      { path: 'user/profile', name: 'Profile', component: c.profile, meta: { titleKey: 'app.profile', business: true } },
      { path: 'redirect/:path(.*)*', component: c.redirect, meta: { business: true, noTag: true } },
    ] },
    ...directories.map(route => ({ ...route, name: route.name ?? 'layout:' + route.path })),
    { path: '/session-error', component: c.error, props: { kind: 'session' } },
    { path: '/401', component: c.error, props: { kind: 'denied' } },
    { path: '/404', component: c.error, props: { kind: 'notFound' } },
    { path: '/:pathMatch(.*)*', name: 'NotFound', component: c.error, props: { kind: 'notFound' } },
  ];
}
