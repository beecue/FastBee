<script setup lang="ts">
import { ref,watch,nextTick } from 'vue';
import type { ElTree } from 'element-plus';
import type { Id } from '../types';
import type { Entity } from '../types/admin';
import { useServices } from '../core/services';
const props=defineProps<{modelValue:Id[];nodes:Entity[];linked:boolean}>(),emit=defineEmits<{'update:modelValue':[value:Id[]];'update:linked':[value:boolean]}>(),s=useServices(),tree=ref<InstanceType<typeof ElTree>>(),expanded=ref(true),all=ref(false),key=ref(0);
/** 界面只回写实际全选键；半选父键仅在提交时合并，避免回灌父键触发子树全选。 */
function changed(){emit('update:modelValue',(tree.value?.getCheckedKeys(false)??[]) as Id[]);}
function getSubmitKeys():Id[]{return [...new Set([...(tree.value?.getCheckedKeys(false)??props.modelValue),...(props.linked?tree.value?.getHalfCheckedKeys()??[]:[])])] as Id[];}
function allIds(nodes:Entity[],enabledOnly=false):Id[]{return nodes.flatMap(node=>[...(enabledOnly&&node.disabled?[]:[node.id as Id]),...allIds((node.children as Entity[]|undefined)??[],enabledOnly)]);}
function toggleAll(){tree.value?.setCheckedKeys(all.value?allIds(props.nodes,true):[]);changed();}
watch([()=>props.modelValue,()=>props.nodes,()=>props.linked,tree],async()=>{await nextTick();const instance=tree.value;if(!instance)return;instance.setCheckedKeys([]);const selected=new Set(props.modelValue.map(String));
  // 按父先子后回显，逐键不级联；不让父键把未选兄弟加入权限集合。
  for(const id of allIds(props.nodes))if(selected.has(String(id)))instance.setChecked(id,true,false);
},{flush:'post'});
defineExpose({getSubmitKeys});
</script>
<template><div><el-checkbox v-model="expanded" @change="key++">{{s.t('admin.expand')}}</el-checkbox><el-checkbox v-model="all" @change="toggleAll">{{s.t('admin.selectAll')}}</el-checkbox><el-checkbox :model-value="linked" @update:model-value="emit('update:linked',Boolean($event))">{{s.t('admin.linked')}}</el-checkbox><el-tree :key="key" ref="tree" :data="nodes" node-key="id" show-checkbox :check-strictly="!linked" :default-expand-all="expanded" :props="{label:'label',children:'children',disabled:'disabled'}" @check="changed" /></div></template>
