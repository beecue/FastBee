<script setup lang="ts">
import { computed } from 'vue';
import { useRoute } from 'vue-router';
import AppIcon from '../AppIcon.vue';
import type { MenuEntry } from '../../types';
import { useServices } from '../../core/services';
import { IOT_GROUP } from '../../core/navigation';

const props = defineProps<{ entries: MenuEntry[]; active?: string; modules?: boolean }>();
const emit = defineEmits<{ group: [path: string] }>();
const s = useServices(), route = useRoute();
const icons: Record<string, string> = {
  [IOT_GROUP]: 'Cpu', '/ai': 'MagicStick', '/video': 'VideoCamera', '/screen': 'DataAnalysis',
};
// 英文模块沿用商业版简称，完整译名保留给悬停提示和辅助技术。
const englishLabels = new Map([
  ['internet of things', 'IoT'], ['artificial intelligence', 'AI'], ['video center', 'Video'],
]);
function moduleLabel(item: MenuEntry) {
  const title = label(item);
  return s.preferences.language === 'en-US' ? englishLabels.get(title.trim().toLowerCase()) ?? title : title;
}
const topMenus = computed(() => {
  const unique = new Map<string, MenuEntry>();
  for (const entry of props.entries) {
    const item = entry.path === '/' && entry.children?.length ? entry.children[0]! : entry;
    const previous = unique.get(item.path);
    if (!previous || (previous.titleKey && item.title)) unique.set(item.path, item);
  }
  return [...unique.values()];
});
const selected = computed(() => props.active === '/'
  ? topMenus.value.find(item => props.entries.some(parent => parent.path === '/' && parent.children?.[0]?.path === item.path))?.path
  : props.active);
function label(item: MenuEntry) {
  return item.titleKey ? s.t(item.titleKey) : item.title ?? item.path;
}
function select(path: string) {
  const item = topMenus.value.find(entry => entry.path === path);
  if (!item || item.external) return;
  if (item.children?.length) emit('group', path);
  else void s.router.push(path);
}
</script>

<template>
  <nav v-if="modules" class="module-nav" :aria-label="s.t('app.menu')">
    <button v-for="item in topMenus" :key="item.path" type="button" class="module-item"
      :data-nav-path="item.path" :aria-current="selected === item.path ? 'true' : undefined"
      :aria-label="label(item)" :title="label(item)" aria-controls="sidebar-menu" @click="emit('group', item.path)">
      <AppIcon :name="icons[item.path] ?? item.icon" />
      <span>{{ moduleLabel(item) }}</span>
    </button>
  </nav>
  <nav v-else class="primary-nav" :aria-label="s.t('app.menu')">
    <el-menu mode="horizontal" :default-active="selected ?? route.path" :ellipsis="true" @select="select">
      <el-menu-item v-for="item in topMenus" :key="item.path" :index="item.path" :data-nav-path="item.path">
        <AppIcon :name="item.icon" />
        <a v-if="item.external" :href="item.external" target="_blank" rel="noopener noreferrer">{{ label(item) }}</a>
        <span v-else>{{ label(item) }}</span>
      </el-menu-item>
    </el-menu>
  </nav>
</template>

<style scoped>
.module-nav {
  display:flex; flex:1; min-width:0; height:100%; overflow-x:auto; scrollbar-width:none;
}
.module-item {
  position:relative; display:inline-flex; align-items:center; justify-content:center;
  flex:none; min-width:96px; gap:8px; padding:0 18px; border:0; background:transparent;
  color:var(--el-text-color-regular); font-size:13px; font-weight:500; white-space:nowrap; cursor:pointer;
}
.module-item :deep(.el-icon) { font-size:16px }
.module-item:hover { background:var(--el-fill-color-light) }
.module-item:focus-visible { outline-offset:-4px }
.module-item[aria-current] {
  background:var(--el-color-primary-light-9); color:var(--el-color-primary); font-weight:600;
}
.module-item[aria-current]::after {
  content:""; position:absolute; inset:auto 18px 0; height:3px; border-radius:2px 2px 0 0; background:currentColor;
}
@media(max-width:1320px) {
  .module-item { min-width:0; padding:0 10px; font-size:13px; gap:5px }
}
@media(max-width:992px) {
  .module-item { min-width:44px; padding:0 10px }
  .module-item > span { display:none }
  .module-item :deep(.el-icon) { font-size:19px }
  .module-item[aria-current]::after { inset-inline:10px }
}
@media(max-width:360px) {
  .module-item { min-width:42px; padding:0 8px }
}
.primary-nav { flex:1; min-width:0; overflow:hidden }
.primary-nav :deep(.el-menu) { border-bottom:0; --el-menu-horizontal-height:56px; background:transparent }
.primary-nav :deep(.el-menu-item) { gap:6px }
.primary-nav a { color:inherit; text-decoration:none }
</style>
