<script setup lang="ts">
import {computed} from 'vue';
import {useRoute} from 'vue-router';
import AppIcon from '../AppIcon.vue';
import type {MenuEntry} from '../../types';
import {useServices} from '../../core/services';
const props=defineProps<{entries:MenuEntry[];active?:string}>(),emit=defineEmits<{group:[path:string]}>(),s=useServices(),route=useRoute();
const topMenus=computed(()=>{const unique=new Map<string,MenuEntry>();for(const entry of props.entries){const item=entry.path==='/'&&entry.children?.length?entry.children[0]!:entry,previous=unique.get(item.path);if(!previous||previous.titleKey&&item.title)unique.set(item.path,item);}return [...unique.values()];});
const selected=computed(()=>props.active==='/'?topMenus.value.find(item=>props.entries.find(parent=>parent.path==='/'&&parent.children?.[0]?.path===item.path))?.path:props.active);
function select(path:string){const item=topMenus.value.find(entry=>entry.path===path);if(!item||item.external)return;if(item.children?.length)emit('group',path);else void s.router.push(path);}
</script>
<template><nav class="primary-nav" :aria-label="s.t('app.menu')"><el-menu mode="horizontal" :default-active="selected??route.path" :ellipsis="true" @select="select"><el-menu-item v-for="item in topMenus" :key="item.path" :index="item.path" :data-nav-path="item.path"><AppIcon :name="item.icon"/><a v-if="item.external" :href="item.external" target="_blank" rel="noopener noreferrer">{{item.titleKey?s.t(item.titleKey):item.title}}</a><span v-else>{{item.titleKey?s.t(item.titleKey):item.title}}</span></el-menu-item></el-menu></nav></template>
<style scoped>.primary-nav{flex:1;min-width:0;overflow:hidden}.primary-nav :deep(.el-menu){border-bottom:0;--el-menu-horizontal-height:56px;background:transparent}.primary-nav :deep(.el-menu-item){gap:6px}.primary-nav a{color:inherit;text-decoration:none}</style>
