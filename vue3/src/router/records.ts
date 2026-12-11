import type { RouteComponent, RouteRecordRaw } from 'vue-router';
import { createAdminRoutes } from './admin';
import { createIotRoutes } from './iot';
import type { ViewRegistry } from './dynamic';
export interface PageComponents { admin?: ViewRegistry; layout: RouteComponent; login: RouteComponent; register: RouteComponent; password: RouteComponent; home: RouteComponent; profile: RouteComponent; error: RouteComponent; redirect: RouteComponent; }
export function createBaseRoutes(c: PageComponents): RouteRecordRaw[] {
  return [
    { path: '/login', name: 'Login', component: c.login },
    { path: '/auth-redirect', component: c.login }, { path: '/bind', component: c.login },
    { path: '/register', name: 'Register', component: c.register },
    { path: '/change-password', name: 'ChangePassword', component: c.password },
    { path: '/', component: c.layout, redirect: '/index', meta: { business: true }, children: [
      { path: 'index', name: 'Index', component: c.home, meta: { titleKey: 'app.home', business: true, affix: true } },
      { path: 'user/profile', name: 'Profile', component: c.profile, meta: { titleKey: 'app.profile', business: true } },
      { path: 'redirect/:path(.*)*', component: c.redirect, meta: { business: true, noTag: true } },
    ] },
    ...createAdminRoutes(c.layout,c.admin??{}),
    ...createIotRoutes(c.layout,c.admin??{}),
    { path: '/session-error', component: c.error, props: { kind: 'session' } },
    { path: '/401', component: c.error, props: { kind: 'denied' } },
    { path: '/404', component: c.error, props: { kind: 'notFound' } },
    { path: '/:pathMatch(.*)*', name: 'NotFound', component: c.error, props: { kind: 'notFound' } },
  ];
}
