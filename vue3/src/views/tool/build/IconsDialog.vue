<script setup lang="ts">
import { computed,ref,type Component } from 'vue';
import * as icons from '@element-plus/icons-vue';
import { useServices } from '../../../core/services';
defineProps<{modelValue:boolean}>();const emit=defineEmits<{'update:modelValue':[value:boolean];select:[value:string]}>(),s=useServices(),filter=ref(''),all:Record<string,Component>=icons;
const names=computed(()=>Object.keys(all).filter(name=>name.toLowerCase().includes(filter.value.toLowerCase())));
function select(name:string){emit('select',name);emit('update:modelValue',false);}
</script>
<template><el-dialog :model-value="modelValue" @update:model-value="emit('update:modelValue',$event)" :title="s.t('fields.icon')" width="min(900px,96vw)"><el-input v-model="filter" :placeholder="s.t('admin.search')" clearable /><div class="icons-list"><button v-for="name in names" :key="name" type="button" @click="select(name)"><component :is="all[name]" /><span>{{name}}</span></button></div></el-dialog></template>
<style scoped>.icons-list{display:grid;grid-template-columns:repeat(auto-fill,minmax(100px,1fr));gap:12px;margin-top:16px;max-height:480px;overflow:auto}.icons-list button{border:1px solid var(--el-border-color-light);background:var(--el-bg-color);color:var(--el-text-color-primary);padding:8px;cursor:pointer;overflow-wrap:anywhere}.icons-list svg{display:block;width:24px;height:24px;margin:0 auto 8px}</style>
