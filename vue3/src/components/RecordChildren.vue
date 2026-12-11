<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../core/services';
import { entities,type Entity,type Field,type Dictionary } from '../types/admin';
import AdminFields from './AdminFields.vue';
const props=defineProps<{modelValue:unknown;fields:Field[];dictionaries:Dictionary}>(),emit=defineEmits<{'update:modelValue':[value:Entity[]]}>(),s=useServices(),rows=computed(()=>entities(props.modelValue));
function add(){emit('update:modelValue',[...rows.value,{}]);}
function remove(index:number){emit('update:modelValue',rows.value.filter((_,position)=>position!==index));}
</script>
<template><section><div class="page-heading"><h3>{{s.t('admin.childRecords')}}</h3><el-button @click="add">{{s.t('admin.add')}}</el-button></div><div v-for="(row,index) in rows" :key="index" class="child-record"><AdminFields :model="row" :fields="fields" :dictionaries="dictionaries" /><el-button type="danger" plain @click="remove(index)">{{s.t('admin.remove')}}</el-button></div></section></template>
<style scoped>.child-record{padding:16px 0;border-top:1px solid var(--el-border-color-light)}</style>
