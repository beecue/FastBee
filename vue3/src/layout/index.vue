<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import { ElMessageBox } from 'element-plus';
import { Fold, FullScreen, Setting, Search, Refresh, Close, MoreFilled } from '@element-plus/icons-vue';
import LanguageSwitch from '../components/LanguageSwitch.vue';
import MenuNode from './MenuNode.vue';
import TopNav from '../components/TopNav/index.vue';
import IframeToggle from './IframeToggle.vue';
import {activeGroup,visibleNavigation} from '../core/navigation';
import {safeExternal,safeRedirect} from '../utils/security';
import RouteCache from './RouteCache.vue';
import logo from '../assets/logo.gif';
import defaultAvatar from '../assets/avatar.jpg';
import type { MenuEntry } from '../types';
import { useServices } from '../core/services';
const s = useServices(), t = s.t, route = useRoute(), mobile = ref(false), drawer = ref(false), settings = ref(false), search = ref('');
const directoryTitles = computed(() => route.meta.directoryTitles as Record<string, string> | undefined);
const entries = computed<MenuEntry[]>(() => visibleNavigation([{ path: '/index', titleKey: 'app.home' }, ...s.menus.entries.filter(item => !['/index','/user/profile'].includes(item.path)), { path: '/user/profile', titleKey: 'app.profile' }],s.router,s.user.roles,s.user.permissions,directoryTitles.value));
const selectedGroup=ref<string>(),currentGroup=computed(()=>activeGroup(entries.value,s.router,route)),group=computed(()=>entries.value.find(item=>item.path===(selectedGroup.value??currentGroup.value)));
const sidebarEntries=computed(()=>s.preferences.topNav&&!mobile.value&&group.value?.children?.length?group.value.children:entries.value);
const frameRoute=computed(()=>!!safeExternal(route.meta.external??route.meta.link));
watch(()=>route.fullPath,()=>{selectedGroup.value=undefined;});
watch(entries,()=>{if(!entries.value.some(item=>item.path===selectedGroup.value))selectedGroup.value=undefined;});
function flatten(items: MenuEntry[]): MenuEntry[] { return items.flatMap(item => item.children?.length ? flatten(item.children) : [item]); }
const results = computed(() => flatten(entries.value).filter(item => (item.titleKey ? t(item.titleKey) : item.title ?? '').toLowerCase().includes(search.value.toLowerCase())));
const activeSidebar=computed(()=>{const target=typeof route.meta.activeMenu==='string'?s.router.resolve(safeRedirect(route.meta.activeMenu,route.path)).path:route.path;return flatten(sidebarEntries.value).find(item=>s.router.resolve(item.path).path===target)?.path??route.path;});
const breadcrumbs = computed(() => route.matched.flatMap(({ path, meta }) => {
  const title = directoryTitles.value?.[path] ?? (meta.titleKey ? t(String(meta.titleKey)) : meta.title);
  return title ? [{ path, title: String(title) }] : [];
}));
function resized() { mobile.value = window.innerWidth <= 992; if (!mobile.value) drawer.value = false; }
function toggle() { if (mobile.value) drawer.value = !drawer.value; else { s.preferences.collapsed = !s.preferences.collapsed; s.preferences.persist(s.storage); } }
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
watch(() => route.fullPath, () => { drawer.value = false; });
watch(() => [s.preferences.dark,s.preferences.showTags,s.preferences.size,s.preferences.topNav], () => { if (typeof document !== 'undefined') document.documentElement.classList.toggle('dark', s.preferences.dark); s.preferences.persist(s.storage); });
onMounted(() => { resized(); window.addEventListener('resize', resized); document.documentElement.classList.toggle('dark', s.preferences.dark); });
onBeforeUnmount(() => window.removeEventListener('resize', resized));
</script>
<template><div class="app-shell" :class="{ collapsed: s.preferences.collapsed, 'mobile-open': drawer, 'top-leaf': s.preferences.topNav&&!mobile&&!group?.children?.length }">
<header class="topbar"><RouterLink class="brand" to="/index"><img :src="logo" :alt="t('app.name')" /><strong v-if="!s.preferences.collapsed || mobile">FastBee</strong></RouterLink><el-button text :icon="Fold" :aria-label="t('app.collapse')" :aria-expanded="drawer" aria-controls="sidebar-menu" @click="toggle" /><TopNav v-if="s.preferences.topNav" :entries="entries" :active="selectedGroup??currentGroup" @group="selectedGroup=$event"/>
<div class="topbar-tools"><el-popover trigger="click" width="300"><template #reference><el-button text :icon="Search" :aria-label="t('app.search')" /></template><el-input v-model="search" :placeholder="t('app.search')" :aria-label="t('app.search')" clearable /><ul class="menu-search"><li v-for="item in results" :key="item.path"><a v-if="item.external" :href="item.external" target="_blank" rel="noopener noreferrer">{{ item.title }}</a><RouterLink v-else :to="item.path">{{ item.titleKey ? t(item.titleKey) : item.title }}</RouterLink></li></ul></el-popover><LanguageSwitch /><el-button class="desktop-tool" text :icon="FullScreen" :aria-label="t('app.fullscreen')" @click="fullscreen" /><el-button text :icon="Setting" :aria-label="t('app.settings')" @click="settings = true" />
<el-dropdown><button class="avatar-button" type="button" :aria-label="t('app.profile')"><el-avatar :src="s.avatarUrl(s.user.user?.avatar) || defaultAvatar" :size="30" /><span>{{ s.user.user?.nickName || s.user.user?.userName }}</span></button><template #dropdown><el-dropdown-menu><el-dropdown-item @click="s.router.push('/user/profile')">{{ t('app.profile') }}</el-dropdown-item><el-dropdown-item divided @click="logout">{{ t('app.logout') }}</el-dropdown-item></el-dropdown-menu></template></el-dropdown></div></header>
<button v-if="drawer" class="sidebar-mask" :aria-label="t('app.close')" @click="drawer = false" />
<aside id="sidebar-menu" class="sidebar" :aria-label="t('app.menu')"><el-menu :collapse="!mobile && s.preferences.collapsed" :collapse-transition="false" :default-active="activeSidebar"><MenuNode v-for="item in sidebarEntries" :key="item.path" :item="item" /></el-menu></aside>
<div class="workspace"><div class="breadcrumb-bar"><el-breadcrumb separator="/"><el-breadcrumb-item to="/index">{{ t('app.home') }}</el-breadcrumb-item><el-breadcrumb-item v-for="item in breadcrumbs.filter(item => item.path !== '/index')" :key="item.path">{{ item.title }}</el-breadcrumb-item></el-breadcrumb><el-button text :icon="Refresh" :aria-label="t('app.refresh')" @click="refresh" /></div>
<nav v-if="s.preferences.showTags" class="tags" :aria-label="t('app.tags')"><div v-for="tag in s.tags.visited" :key="tag.path" class="tag" :class="{ active: route.path === tag.path }"><RouterLink :to="tag.fullPath">{{ tag.titleKey ? t(tag.titleKey) : tag.title }}</RouterLink><button v-if="!tag.affix" :aria-label="t('app.close')" @click="close(tag.path)"><el-icon><Close /></el-icon></button></div><el-dropdown @command="tagAction"><el-button text :icon="MoreFilled" :aria-label="t('app.actions')" /><template #dropdown><el-dropdown-menu><el-dropdown-item command="refresh">{{ t('app.refresh') }}</el-dropdown-item><el-dropdown-item command="close">{{ t('app.close') }}</el-dropdown-item><el-dropdown-item command="others">{{ t('app.closeOthers') }}</el-dropdown-item><el-dropdown-item command="all">{{ t('app.closeAll') }}</el-dropdown-item></el-dropdown-menu></template></el-dropdown></nav>
<main class="app-main"><RouterView v-slot="{ Component }"><RouteCache :view="frameRoute?null:Component" /></RouterView><IframeToggle/></main></div>
<el-drawer v-model="settings" :title="t('app.settings')" size="min(360px, 100vw)"><el-form label-position="top"><el-form-item :label="t('app.topNav')"><el-switch v-model="s.preferences.topNav"/></el-form-item><el-form-item :label="t('app.dark')"><el-switch v-model="s.preferences.dark" /></el-form-item><el-form-item :label="t('app.tags')"><el-switch v-model="s.preferences.showTags" /></el-form-item><el-form-item :label="t('app.size')"><el-select v-model="s.preferences.size"><el-option v-for="size in (['default','small','large'] as const)" :key="size" :value="size" :label="t(size === 'default' ? 'app.defaultSize' : 'app.' + size)" /></el-select></el-form-item><LanguageSwitch /></el-form></el-drawer>
</div></template>

<style scoped>.app-shell.top-leaf .sidebar{display:none}.app-shell.top-leaf .workspace{margin-left:0}</style>
