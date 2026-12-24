<script setup lang="ts">
import { computed, defineAsyncComponent, provide, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { isNavigationFailure, NavigationFailureType, useRoute } from 'vue-router';
import { ElMessageBox } from 'element-plus';
import { ArrowLeft, ArrowRight, Fold, Sunny, Moon, MagicStick, FullScreen, Setting, Search, Refresh, Close, MoreFilled } from '@element-plus/icons-vue';
import { defaultTheme } from '../stores';
import { searchMenu } from './menu-search';
import LanguageSwitch from '../components/LanguageSwitch.vue';
import MenuNode from './MenuNode.vue';
import TopNav from '../components/TopNav/index.vue';
import IframeToggle from './IframeToggle.vue';
import { activeGroup, IOT_GROUP, navigationGroups, usesModuleNavigation, visibleNavigation } from '../core/navigation';
import {safeExternal,safeRedirect} from '../utils/security';
import RouteCache from './RouteCache.vue';
import BrandMark from '../components/BrandMark.vue';
import defaultAvatar from '../assets/avatar.jpg';
import type { MenuEntry } from '../types';
import { aiAccess } from '../api/ai';
import { chatChange, type ChatChange } from '../core/chat-change';
import { useServices } from '../core/services';
const s = useServices(), t = s.t, route = useRoute(), mobile = ref(false), drawer = ref(false), settings = ref(false), search = ref('');
const directoryTitles = computed(() => route.meta.directoryTitles as Record<string, string> | undefined);
// 只替换内置助手菜单名，管理员自定义的标题仍按原样展示。
function isChatTitle(path: string, title: unknown) {
  return path === '/ai/chat' && (title === '物联网助手' || title === 'IoT Assistant' || title === t('ai.title'));
}
function menuTitles(items: MenuEntry[]): MenuEntry[] {
  return items.map(item => {
    if (item.children?.length) return { ...item, children: menuTitles(item.children) };
    return isChatTitle(item.path, item.title) ? { ...item, titleKey: 'consoleUi.chat' } : item;
  });
}
const entries = computed(() => menuTitles(visibleNavigation([
  { path: '/index', titleKey: 'app.home', icon: 'home' },
  ...s.menus.entries.filter(item => !['/index', '/user/profile'].includes(item.path)),
  { path: '/user/profile', titleKey: 'app.profile' },
], s.router, s.user.roles, s.user.permissions, directoryTitles.value)));
const modules = computed(() => usesModuleNavigation(s.menus.source));
const showTop = computed(() => modules.value || s.preferences.topNav);
const topEntries = computed(() => modules.value ? navigationGroups(entries.value) : entries.value);
// 分组导航默认隐藏标签页，旧版布局的标签偏好单独保留。
const viewTags = computed({
  get: () => modules.value ? s.preferences.moduleTags : s.preferences.showTags,
  set: value => { if (modules.value) s.preferences.moduleTags = value; else s.preferences.showTags = value; },
});
const AssistantChat = defineAsyncComponent(async () => (await import('../views/ai/chat/index.vue')).default);
const can = aiAccess(s);
const assistant = computed(() => modules.value && can('chat:add')
  && flatten(entries.value).some(entry => !entry.external && entry.path === '/ai/chat'));
const panelOpen = ref(false), panelMounted = ref(false);
const assistantTrigger = ref<HTMLButtonElement>();
provide(chatChange, ref<ChatChange>());
function toggleAssistant() {
  panelMounted.value = true;
  panelOpen.value = !panelOpen.value;
  if (!panelOpen.value) assistantTrigger.value?.focus?.();
}
async function expandAssistant() {
  if (route.path !== '/ai/chat' && await s.router.push('/ai/chat')) return;
  panelOpen.value = false;
}
watch([assistant, () => s.user.epoch, () => s.user.token], () => {
  panelOpen.value = panelMounted.value = false;
}, { flush: 'sync' });
const selectedGroup = ref<string>();
const currentGroup = computed(() => activeGroup(topEntries.value, s.router, route)
  ?? (modules.value ? topEntries.value[0]?.path : undefined));
const group = computed(() => topEntries.value.find(item => item.path === (selectedGroup.value ?? currentGroup.value)));
const sidebarEntries = computed(() => {
  if (modules.value) return group.value?.children ?? [];
  if (s.preferences.topNav && !mobile.value && group.value?.children?.length) return group.value.children;
  return entries.value;
});
const frameRoute = computed(() => !!safeExternal(route.meta.external ?? route.meta.link));
watch(() => route.fullPath, () => { selectedGroup.value = undefined; });
watch(topEntries, items => {
  if (!items.some(item => item.path === selectedGroup.value)) selectedGroup.value = undefined;
});
function flatten(items: MenuEntry[]): MenuEntry[] {
  return items.flatMap(item => item.children?.length ? flatten(item.children) : [item]);
}
async function selectGroup(path: string) {
  const entry = topEntries.value.find(item => item.path === path);
  if (!entry) return;
  if (!modules.value) {
    selectedGroup.value = path;
    return;
  }
  // 切换模块时只导航到已授权的可见页面。纯外链分组由用户在侧栏明确打开。
  const first = flatten([entry]).find(item => !item.external);
  if (!first) {
    selectedGroup.value = path;
    if (mobile.value) drawer.value = true;
    return;
  }
  const failure = await s.router.push(first.path);
  if (!failure || isNavigationFailure(failure, NavigationFailureType.duplicated)) {
    selectedGroup.value = undefined;
    drawer.value = false;
  }
}
const results = computed(() => searchMenu(entries.value, search.value, t));
const activeSidebar = computed(() => {
  const target = typeof route.meta.activeMenu === 'string'
    ? s.router.resolve(safeRedirect(route.meta.activeMenu, route.path)).path : route.path;
  const items = flatten(sidebarEntries.value);
  const exact = items.find(item => s.router.resolve(item.path).path === target);
  // 旧菜单用 /iot/device，新版隐藏编辑路由的 activeMenu 可能仍有 /list 后缀。
  const list = !exact && target.endsWith('/list')
    ? items.find(item => s.router.resolve(item.path).path === target.slice(0, -5)) : undefined;
  return (exact ?? list)?.path ?? route.path;
});
const breadcrumbs = computed(() => {
  const parts = route.matched.flatMap(({ path, meta }) => {
    const title = directoryTitles.value?.[path] ?? (meta.titleKey ? t(String(meta.titleKey)) : meta.title);
    return title ? [{ path, title: isChatTitle(path, title) ? t('consoleUi.chat') : String(title) }] : [];
  });
  if (!modules.value) return parts;
  // 编辑、设备列表等沿用独立布局，路由匹配链中可能缺少新增的物联网分组。
  const iot = topEntries.value.find(item => item.path === IOT_GROUP);
  if (iot?.title && !parts.some(item => item.path === IOT_GROUP)
      && (directoryTitles.value?.[IOT_GROUP] || (route.meta.activeMenu && activeGroup(topEntries.value, s.router, route) === IOT_GROUP))) {
    parts.unshift({ path: IOT_GROUP, title: iot.title });
  }
  return parts.filter((item, i) => item.title !== parts[i - 1]?.title);
});
function resized() { mobile.value = window.innerWidth <= 992; if (!mobile.value) drawer.value = false; }
function toggle() { if (mobile.value) drawer.value = !drawer.value; else { s.preferences.collapsed = !s.preferences.collapsed; } }
async function logout() { try { await ElMessageBox.confirm(t('app.logoutConfirm'), t('app.logout'), { confirmButtonText: t('app.confirm'), cancelButtonText: t('app.cancel'), type: 'warning' }); await s.logout(); } catch { /* 用户取消。 */ } }
/** 当前页和刷新版本保留到离开成功，取消导航时不动原标签。 */
async function close(path: string) {
  const index = s.tags.visited.findIndex(tag => tag.path === path);
  if (index < 0 || s.tags.visited[index]!.affix) return;
  if (route.path === path) {
    const target = s.tags.visited[index - 1] ?? s.tags.visited[index + 1];
    const epoch = s.user.epoch;
    const failure = await s.router.push(target?.fullPath ?? '/index');
    if (failure || epoch !== s.user.epoch || route.path === path) return;
  }
  s.tags.close(path);
}
async function tagAction(command: string) {
  if (command === 'refresh') refresh();
  else if (command === 'close') await close(route.path);
  else if (command === 'others') s.tags.closeOthers(route.path);
  else if (command === 'all') {
    const epoch = s.user.epoch;
    if (route.fullPath !== '/index' && await s.router.push('/index')) return;
    if (epoch === s.user.epoch && route.path === '/index') s.tags.closeAll();
  }
}
function refresh() { s.tags.refresh(route.path); }
async function fullscreen() { try { if (document.fullscreenElement) await document.exitFullscreen(); else await document.documentElement.requestFullscreen(); } catch { s.ui.warning(t('request.failed')); } }
watch(() => route.fullPath, () => { drawer.value = false; search.value = ''; });
watch(() => s.preferences.$state, () => s.preferences.persistLayout(s.storage), { deep: true });
const initialTitle = typeof document === 'undefined' ? '' : document.title;
const title = computed(() => route.meta.titleKey ? t(String(route.meta.titleKey)) : String(route.meta.title ?? ''));
const shades = [3, 5, 7, 8, 9];
function applyTheme(color: string, dark: boolean) {
  const style = document.documentElement.style;
  if (!style) return;
  const set = (key: string, value: string) => {
    if (color.toLowerCase() === defaultTheme.toLowerCase()) style.removeProperty(key);
    else style.setProperty(key, value);
  };
  set('--el-color-primary', color);
  for (const shade of shades) {
    set('--el-color-primary-light-' + shade, 'color-mix(in srgb, ' + color + ', ' + (dark ? '#141414' : 'white') + ' ' + shade * 10 + '%)');
  }
  set('--el-color-primary-dark-2', 'color-mix(in srgb, ' + color + ', ' + (dark ? 'white' : 'black') + ' 20%)');
}
onMounted(() => {
  resized();
  window.addEventListener('resize', resized);
  watch(() => [s.preferences.dark, s.preferences.theme], () => {
    document.documentElement.classList.toggle('dark', s.preferences.dark);
    applyTheme(s.preferences.theme, s.preferences.dark);
  }, { immediate: true });
  watch(() => [s.preferences.dynamicTitle, title.value], () => {
    document.title = s.preferences.dynamicTitle && title.value ? title.value + ' - ' + t('app.name') : initialTitle;
  }, { immediate: true });
});
onBeforeUnmount(() => {
  window.removeEventListener('resize', resized);
  document.title = initialTitle;
  applyTheme(defaultTheme, false);
});
</script>
<template><div class="app-shell" :class="{ unfixed: !s.preferences.fixedHeader, collapsed: s.preferences.collapsed, 'mobile-open': drawer, 'copilot-open': panelOpen, 'module-layout': modules, 'top-leaf': showTop && !mobile && !group?.children?.length }">
<div v-if="s.tags.navigating" role="progressbar" :aria-label="t('app.loading')" class="navigation-progress" />
<header class="topbar">
  <RouterLink v-if="s.preferences.sidebarLogo" class="brand" to="/index" :aria-label="t('app.name')">
    <BrandMark />
    <span v-if="!s.preferences.collapsed && !mobile" class="brand-title">
      <strong>FastBee</strong><small>{{ t('consoleUi.edition') }}</small>
    </span>
  </RouterLink>
  <el-button v-if="mobile || !modules" text :icon="Fold" :aria-label="t('app.collapse')"
    :aria-expanded="mobile ? drawer : !s.preferences.collapsed" aria-controls="sidebar-menu" @click="toggle" />
  <TopNav v-if="showTop" :entries="topEntries" :modules="modules" :active="group?.path" @group="selectGroup" />
  <div class="topbar-tools">
    <button v-if="assistant" ref="assistantTrigger" type="button" class="assistant-link"
      :title="t('consoleUi.assistant')" :aria-label="t('consoleUi.assistant')" :aria-expanded="panelOpen"
      :aria-controls="panelMounted ? 'ai-copilot' : undefined" @click="toggleAssistant">
      <el-icon><MagicStick /></el-icon><span>{{ t('consoleUi.assistant') }}</span>
    </button>
    <div class="topbar-language">
      <span aria-hidden="true">{{ s.preferences.language === 'zh-CN' ? 'CN' : 'EN' }}</span>
      <LanguageSwitch />
    </div>
    <el-popover trigger="click" width="300">
      <template #reference>
        <el-button text :icon="Search" :aria-label="t('app.search')" :title="t('app.search')" />
      </template>
      <el-input v-model="search" :placeholder="t('app.search')" :aria-label="t('app.search')" clearable />
      <ul class="menu-search">
        <li v-for="item in results" :key="item.path">
          <a v-if="item.external" :href="item.external" target="_blank" rel="noopener noreferrer">{{ item.label }}</a>
          <RouterLink v-else :to="item.path">{{ item.label }}</RouterLink>
        </li>
      </ul>
    </el-popover>
    <el-button class="desktop-tool" text :icon="FullScreen" :aria-label="t('app.fullscreen')" :title="t('app.fullscreen')" @click="fullscreen" />
    <el-button class="desktop-tool" text :icon="s.preferences.dark ? Moon : Sunny" :aria-label="t('app.dark')"
      :title="t('app.dark')" :aria-pressed="s.preferences.dark" @click="s.preferences.dark = !s.preferences.dark" />
    <el-button text :icon="Setting" :aria-label="t('app.settings')" :title="t('app.settings')" @click="settings = true" />
    <el-dropdown>
      <button class="avatar-button" type="button" :aria-label="t('app.profile')" :title="s.user.user?.nickName || s.user.user?.userName">
        <el-avatar :src="s.avatarUrl(s.user.user?.avatar) || defaultAvatar" :size="30" />
        <span>{{ s.user.user?.nickName || s.user.user?.userName }}</span>
      </button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item @click="s.router.push('/user/profile')">{{ t('app.profile') }}</el-dropdown-item>
          <el-dropdown-item @click="refresh">{{ t('app.refresh') }}</el-dropdown-item>
          <el-dropdown-item divided @click="logout">{{ t('app.logout') }}</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </div>
</header>
<button v-if="drawer" class="sidebar-mask" :aria-label="t('app.close')" @click="drawer = false" />
<aside id="sidebar-menu" class="sidebar" :class="s.preferences.sideTheme" :aria-label="t('app.menu')">
  <div class="side-scroll">
    <el-menu :key="modules ? group?.path : undefined" :collapse="!mobile && s.preferences.collapsed"
      :collapse-transition="false" :default-active="activeSidebar">
      <MenuNode v-for="item in sidebarEntries" :key="item.path" :item="item" />
    </el-menu>
  </div>
  <button v-if="modules && !mobile" type="button" class="side-footer" :aria-label="t('app.collapse')"
    :title="t('app.collapse')" :aria-expanded="!s.preferences.collapsed" aria-controls="sidebar-menu" @click="toggle">
    <span v-if="!s.preferences.collapsed">V 3.0.0</span>
    <el-icon><ArrowRight v-if="s.preferences.collapsed" /><ArrowLeft v-else /></el-icon>
  </button>
</aside>
<div class="workspace" :class="{ 'with-tags': viewTags }">
  <div v-if="!modules || route.path !== '/index'" class="breadcrumb-bar">
    <el-breadcrumb :separator-icon="ArrowRight">
      <el-breadcrumb-item v-if="!modules" to="/index">{{ t('app.home') }}</el-breadcrumb-item>
      <el-breadcrumb-item v-for="item in breadcrumbs.filter(item => item.path !== '/index')" :key="item.path"
        :class="{ 'crumb-group': modules && item.path === IOT_GROUP && breadcrumbs.length > 2 }">
        {{ item.title }}
      </el-breadcrumb-item>
    </el-breadcrumb>
    <el-button v-if="!modules" text :icon="Refresh" :aria-label="t('app.refresh')" @click="refresh" />
  </div>
<nav v-if="viewTags" class="tags" :aria-label="t('app.tags')"><div v-for="tag in s.tags.visited" :key="tag.path" class="tag" :class="{ active: route.path === tag.path }"><RouterLink :to="tag.fullPath">{{ tag.titleKey ? t(tag.titleKey) : tag.title }}</RouterLink><button v-if="!tag.affix" :aria-label="t('app.close')" @click="close(tag.path)"><el-icon><Close /></el-icon></button></div><el-dropdown @command="tagAction"><el-button text :icon="MoreFilled" :aria-label="t('app.actions')" /><template #dropdown><el-dropdown-menu><el-dropdown-item command="refresh">{{ t('app.refresh') }}</el-dropdown-item><el-dropdown-item command="close">{{ t('app.close') }}</el-dropdown-item><el-dropdown-item command="others">{{ t('app.closeOthers') }}</el-dropdown-item><el-dropdown-item command="all">{{ t('app.closeAll') }}</el-dropdown-item></el-dropdown-menu></template></el-dropdown></nav>
<main class="app-main"><RouterView v-slot="{ Component }"><RouteCache :view="frameRoute?null:Component" /></RouterView><IframeToggle/></main></div>
<aside v-if="assistant && panelMounted" v-show="panelOpen" id="ai-copilot" class="copilot"
  :aria-label="t('consoleUi.assistant')">
  <AssistantChat panel :visible="panelOpen" @close="toggleAssistant" @expand="expandAssistant" />
</aside>
<el-drawer v-model="settings" :title="t('app.settings')" size="min(360px, 100vw)"><el-form label-position="top">
<fieldset data-layout="sideTheme" class="sidebar-options">
  <legend>{{ t('app.sideTheme') }}</legend>
  <label><input type="radio" name="sideTheme" value="auto" :checked="s.preferences.sideTheme === 'auto'" @change="s.preferences.sideTheme = 'auto'" />{{ t('app.followTheme') }}</label>
  <label><input type="radio" name="sideTheme" value="theme-light" :checked="s.preferences.sideTheme === 'theme-light'" @change="s.preferences.sideTheme = 'theme-light'" />{{ t('app.lightSidebar') }}</label>
  <label><input type="radio" name="sideTheme" value="theme-dark" :checked="s.preferences.sideTheme === 'theme-dark'" @change="s.preferences.sideTheme = 'theme-dark'" />{{ t('app.darkSidebar') }}</label>
</fieldset>
<el-form-item :label="t('app.primaryColor')">
  <input type="color" :value="s.preferences.theme" @input="s.preferences.theme = ($event.target as HTMLInputElement).value" :aria-label="t('app.primaryColor')" />
</el-form-item>
<el-form-item v-for="key in (['fixedHeader','sidebarLogo','dynamicTitle'] as const)" :key="key" :data-layout="key" :label="t('app.' + key)">
  <el-switch v-model="s.preferences[key]" :aria-label="t('app.' + key)" />
</el-form-item>
<el-form-item v-if="!modules" :label="t('app.topNav')"><el-switch v-model="s.preferences.topNav"/></el-form-item><el-form-item :label="t('app.dark')"><el-switch v-model="s.preferences.dark" /></el-form-item><el-form-item :label="t('app.tags')"><el-switch v-model="viewTags" /></el-form-item><el-form-item :label="t('app.size')"><el-select v-model="s.preferences.size"><el-option v-for="size in (['default','small','large'] as const)" :key="size" :value="size" :label="t(size === 'default' ? 'app.defaultSize' : 'app.' + size)" /></el-select></el-form-item><LanguageSwitch />
<el-button data-layout-reset @click="s.preferences.resetLayout(s.storage)">{{ t('app.resetLayout') }}</el-button>
</el-form></el-drawer>
</div></template>

<style scoped>.app-shell.top-leaf .sidebar{display:none}.app-shell.top-leaf .workspace{margin-left:0}
.navigation-progress{position:fixed;inset:0 0 auto;height:3px;z-index:3000;pointer-events:none;background:var(--el-color-primary-light-7)}
.navigation-progress::after{content:"";display:block;height:100%;width:40%;background:var(--el-color-primary);animation:progress 1.25s ease-in-out infinite alternate}
@keyframes progress{to{transform:translateX(150%)}}
@media(prefers-reduced-motion:reduce){.navigation-progress::after{animation:none;width:100%}}
.sidebar-options{display:flex;flex-wrap:wrap;gap:10px;border:none;padding:0;margin:0 0 20px;color:var(--el-text-color-regular)}
.sidebar-options legend{padding:0;margin-bottom:8px}
.sidebar-options label,input[type=color]{cursor:pointer}
input[type=color]{height:36px;width:72px;border:1px solid var(--el-border-color);background:var(--el-bg-color)}
[data-layout-reset]{margin-left:12px}
.sidebar.theme-light{--panel-bg:#fff;--panel-text:#303133;--panel-hover:#f0f3fa;--panel-active:#335acb}
.sidebar.theme-dark{--panel-bg:#202735;--panel-text:#e4e7ed;--panel-hover:#33425b;--panel-active:#a5c4ff}
.sidebar:is(.theme-dark,.theme-light){background:var(--panel-bg)}
.sidebar:is(.theme-dark,.theme-light) :deep(.el-menu){
  --el-menu-bg-color:var(--panel-bg);--el-menu-text-color:var(--panel-text);
  --el-menu-hover-bg-color:var(--panel-hover);--el-menu-active-color:var(--panel-active)
}
.sidebar:is(.theme-dark,.theme-light) :deep(.is-active.el-menu-item){background:var(--panel-hover)}
.unfixed .topbar{position:relative}
.unfixed .workspace{margin-top:0}
@media(min-width:993px){.unfixed .sidebar{position:sticky;float:left;top:0;height:calc(100dvh - 60px)}}
.breadcrumb-bar{overflow-wrap:anywhere}
.menu-search{max-height:50vh;overflow:auto;overflow-wrap:anywhere}
.menu-search a{display:block;padding:6px 0}
.tag a{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;max-width:32vw}
@media(max-width:480px){
  .topbar{gap:2px;padding-right:2px}
  .topbar :deep(.el-button){padding-inline:8px;margin-left:0}
  .topbar :deep(.language-select){width:100px}
  .avatar-button :deep(.el-avatar){display:inline-flex}
  .avatar-button{padding-inline:2px}
  .tag{gap:4px;padding-inline:6px}
  .tag a{max-width:29vw}
  .tag button{flex:none}
}
.assistant-link { cursor:pointer; color:var(--fb-accent); height:34px }
.assistant-link[aria-expanded=true] { border-color:var(--fb-accent) }
.copilot-open { --copilot-width:clamp(320px,34vw,560px) }
@media(prefers-reduced-motion:no-preference) {
  .copilot-open .copilot { animation:show-copilot .16s ease-out }
  @keyframes show-copilot { from { opacity:0; transform:translateX(12px) } }
}
.copilot-open .workspace { margin-right:var(--copilot-width) }
.copilot {
  position:fixed; inset:var(--header-height) 0 0 auto; width:var(--copilot-width); z-index:12;
  background:var(--fb-surface); border-left:1px solid var(--fb-border);
}
@media(max-width:1099px) {
  .copilot-open { --copilot-height:min(52dvh,420px) }
  .copilot-open .workspace { margin-right:0; padding-bottom:var(--copilot-height) }
  .copilot-open .workspace:has(.overview) { height:auto; min-height:calc(100dvh - var(--header-height)) }
  .copilot {
    inset:auto 0 0; width:100%; height:var(--copilot-height);
    border:0; border-top:1px solid var(--fb-border); box-shadow:0 -4px 20px rgb(22 46 88 / 6%);
  }
}
@media(max-width:680px) {
  .assistant-link { padding:7px; height:30px }
  .assistant-link span { display:none }
}
@media(max-width:360px) {
  .topbar :deep(.module-item) { min-width:37px; padding-inline:6px }
}
</style>
