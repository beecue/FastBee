<script setup lang="ts">
import { computed } from 'vue';
import AppIcon from '../components/AppIcon.vue';
import type { MenuEntry } from '../types';
import { useServices } from '../core/services';
const props = defineProps<{ item: MenuEntry }>();
const icons: Record<string, string> = {
  '/index': 'House', '/iot': 'Cpu', '/netty': 'Connection', '/system': 'Setting',
  '/ruleengine': 'Share', '/monitor': 'Odometer', '/dataCenter': 'Coin', '/tool': 'Tools',
  '/ai/chat': 'ChatLineSquare', '/ai/chatRecord': 'List', '/ai/modelService': 'Operation',
  '/video/sip': 'VideoCamera', '/video/mediaServer': 'SetUp', '/user/profile': 'User',
};
const icon = computed(() => icons[props.item.path] ?? (props.item.external ? 'Link' : props.item.icon));
const s = useServices();
</script>
<template><el-sub-menu v-if="item.children?.length" :index="item.path"><template #title><AppIcon :name="icon" /><span>{{ item.titleKey ? s.t(item.titleKey) : item.title }}</span></template><MenuNode v-for="child in item.children" :key="child.path" :item="child" /></el-sub-menu>
<el-menu-item v-else :index="item.path" @click="item.external ? undefined : s.router.push(item.path)"><AppIcon :name="icon" /><template #title><a v-if="item.external" :href="item.external" target="_blank" rel="noopener noreferrer">{{ item.title }}</a><span v-else>{{ item.titleKey ? s.t(item.titleKey) : item.title }}</span></template></el-menu-item></template>
