import { createRouter, createWebHistory } from 'vue-router';
import Layout from '../layout/index.vue';
import ParentView from '../layout/ParentView.vue';
import InnerLink from '../layout/InnerLink.vue';
import { createBaseRoutes } from './records';
import { createDynamicRoutes } from './dynamic';
import type { ViewRegistry } from './dynamic';
const pages: ViewRegistry = {};
// 固定大屏只有独立入口，内部面板随页面加载，避免逐个注册为菜单候选和分包。
const imports = import.meta.glob<import('vue').Component>(
  ['../views/**/*.vue', '!../views/bigScreen/**/*.vue'], { import: 'default' },
);
Object.entries(imports).forEach(([path, component]) => { const key = path.replace('../views/', '').replace(/\.vue$/, ''); if (['index','user/profile','ai/chat/index','ai/chatRecord/index','ai/modelService/index'].includes(key)||/^(system|monitor|tool|iot|dataCenter)\//.test(key)) pages[key] = component; });
pages['system/user/profile/index'] = pages['user/profile']!;
export function createAppRouter() {
  const router = createRouter({ history: createWebHistory(import.meta.env.BASE_URL), scrollBehavior: (_to, _from, saved) => saved ?? { top: 0 }, routes: createBaseRoutes({
    layout: Layout, login: () => import('../views/login.vue'), register: () => import('../views/register.vue'),
    bigScreen: () => import('../views/bigScreen/home.vue'),
    password: () => import('../views/change-password.vue'),
    home: () => import('../views/index.vue'), profile: () => import('../views/user/profile.vue'),
    error: () => import('../views/error.vue'), redirect: () => import('../views/redirect.vue'), admin:pages,
  }) });
  return { router, routes: createDynamicRoutes(router, pages, Layout, ParentView, InnerLink) };
}
