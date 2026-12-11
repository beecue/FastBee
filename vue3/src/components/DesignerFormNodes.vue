<script setup lang="ts">
import type { DesignerNode } from '../core/designer';
import type { Entity } from '../types/admin';
import DesignerControl from './DesignerControl.vue';
defineProps<{nodes:DesignerNode[];model:Entity;gutter:number;justify?:string;align?:string}>();
</script>
<template><el-row :gutter="gutter" :justify="justify as 'start'|'end'|'center'|'space-around'|'space-between'|'space-evenly'" :align="align as 'top'|'middle'|'bottom'"><el-col v-for="node in nodes" :key="node.formId" :span="Number(node.span??24)"><DesignerFormNodes v-if="node.layout==='rowFormItem'" :nodes="node.children" :model="model" :gutter="Number(node.gutter??16)" :justify="String(node.justify??'start')" :align="String(node.align??'top')" /><el-form-item v-else :label="node.label" :prop="node.vModel" :label-width="node.labelWidth?Number(node.labelWidth):undefined" :required="node.required===true"><DesignerControl :node="node" :model-value="model[node.vModel]" @update:model-value="model[node.vModel]=$event" /></el-form-item></el-col></el-row></template>
