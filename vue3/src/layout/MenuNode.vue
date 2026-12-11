<script setup lang="ts">
import AppIcon from '../components/AppIcon.vue';
import type { MenuEntry } from '../types';
import { useServices } from '../core/services';
defineProps<{ item: MenuEntry }>();
const s = useServices();
</script>
<template><el-sub-menu v-if="item.children?.length" :index="item.path"><template #title><AppIcon :name="item.icon ?? (item.titleKey === 'app.home' ? 'home' : item.titleKey === 'app.profile' ? 'user' : undefined)" /><span>{{ item.titleKey ? s.t(item.titleKey) : item.title }}</span></template><MenuNode v-for="child in item.children" :key="child.path" :item="child" /></el-sub-menu>
<el-menu-item v-else :index="item.path" @click="item.external ? undefined : s.router.push(item.path)"><AppIcon :name="item.icon ?? (item.titleKey === 'app.home' ? 'home' : item.titleKey === 'app.profile' ? 'user' : undefined)" /><template #title><a v-if="item.external" :href="item.external" target="_blank" rel="noopener noreferrer">{{ item.title }}</a><span v-else>{{ item.titleKey ? s.t(item.titleKey) : item.title }}</span></template></el-menu-item></template>
