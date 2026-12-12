<script setup lang="ts">
import {computed,ref} from 'vue';
import * as elementIcons from '@element-plus/icons-vue';
import {legacyIcons} from '../../core/icons';
import {useServices} from '../../core/services';
import AppIcon from '../AppIcon.vue';
const props=defineProps<{activeIcon?:string}>(),emit=defineEmits<{selected:[name:string];cancel:[]}>(),s=useServices(),filter=ref('');
const names=[...new Set([...Object.keys(legacyIcons),...Object.keys(elementIcons)])].sort(),filtered=computed(()=>names.filter(name=>name.toLowerCase().includes(filter.value.trim().toLowerCase())));
const unknown=computed(()=>!!props.activeIcon&&!names.includes(props.activeIcon));
function reset(){filter.value='';}
defineExpose({reset});
</script>
<template><div class="icon-picker"><el-input v-model="filter" :placeholder="s.t('admin.search')" :aria-label="s.t('fields.icon')" clearable/><p v-if="activeIcon" class="icon-current"><AppIcon :name="activeIcon"/><span>{{activeIcon}}</span><el-tag v-if="unknown" type="info">{{s.t('app.unknownIcon')}}</el-tag></p><div class="icons-list"><button v-for="name in filtered" :key="name" type="button" :data-icon="name" :aria-pressed="activeIcon===name" @click="emit('selected',name)"><AppIcon :name="name"/><span>{{name}}</span></button></div><el-empty v-if="!filtered.length" :description="s.t('app.empty')"/><el-button @click="emit('cancel')">{{s.t('app.cancel')}}</el-button></div></template>
<style scoped>.icon-current{display:flex;gap:8px;align-items:center;overflow-wrap:anywhere}.icons-list{display:grid;grid-template-columns:repeat(auto-fill,minmax(110px,1fr));gap:12px;margin:16px 0;max-height:440px;overflow:auto}.icons-list button{display:flex;gap:6px;align-items:center;border:1px solid var(--el-border-color-light);background:var(--el-bg-color);color:var(--el-text-color-primary);padding:10px;cursor:pointer;overflow-wrap:anywhere;min-width:0;text-align:left}.icons-list button[aria-pressed=true]{border-color:var(--el-color-primary);background:var(--el-color-primary-light-9)}.icons-list button:focus-visible{outline:2px solid var(--el-color-primary);outline-offset:1px}</style>
