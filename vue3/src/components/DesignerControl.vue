<script setup lang="ts">
import * as icons from '@element-plus/icons-vue';
import { computed,ref } from 'vue';
import { useServices } from '../core/services';
import { entity,entities,text } from '../types/admin';
import { designerTimeLimits,type DesignerNode } from '../core/designer';
import type { UploadRequestOptions } from 'element-plus';
const props=defineProps<{node:DesignerNode;modelValue?:unknown}>(),emit=defineEmits<{'update:modelValue':[value:unknown]}>(),s=useServices();
const control=ref<{submit?:()=>void}>();
const color=(value:unknown)=>/^(?:#[a-f0-9]{3,8}|[a-z]{1,20})$/i.test(text(value))?text(value):undefined;
const styles=computed(()=>({width:/^[\d.]+(px|%|em|rem|vw|vh)$/.test(text(entity(props.node.style).width))?text(entity(props.node.style).width):'100%',...(props.node.tag==='el-switch'?{'--el-switch-on-color':color(props.node['active-color']),'--el-switch-off-color':color(props.node['inactive-color'])}:{})}));
const attrs=computed(()=>Object.fromEntries(Object.entries(props.node).filter(([key])=>!['label','tag','tagIcon','vModel','formId','renderKey','layout','children','options','regList','defaultValue','document','style','action','props','picker-options'].includes(key)&&!/^on/i.test(key))));
const icon=(name:unknown)=>icons[text(name) as keyof typeof icons];
const times=computed(()=>designerTimeLimits(text(entity(props.node['picker-options']).selectableRange)));
const options=computed(()=>entities(props.node.options));
async function upload(options:UploadRequestOptions){try{const data=new FormData();data.append(text(props.node.name)||'file',options.file);const limit=Number(props.node.fileSize??5)*(props.node.sizeUnit==='KB'?1024:1024*1024);if(options.file.size>limit)throw Error(s.t('validation.fileImage'));const path=text(props.node.action);if(!path.startsWith('/')||path.startsWith('//'))throw Error(s.t('request.failed'));const result=await s.http.request<{code:number;fileName?:string}>({url:path,method:'POST',data});emit('update:modelValue',result.fileName);return result;}catch(error){s.ui.error(error instanceof Error?error.message:s.t('request.failed'));throw error;}}
</script>
<template><component ref="control" :is="node.tag" v-bind="attrs" :prefix-icon="icon(node['prefix-icon'])" :suffix-icon="icon(node['suffix-icon'])" :model-value="modelValue" @update:model-value="emit('update:modelValue',$event)" :style="styles" :props="node.tag==='el-cascader'?{...entity(node.props),label:node.labelKey||'label',value:node.valueKey||'value',children:node.childrenKey||'children'}:undefined" :disabled-hours="node.tag==='el-time-picker'?times.disabledHours:undefined" :disabled-minutes="node.tag==='el-time-picker'?times.disabledMinutes:undefined" :disabled-seconds="node.tag==='el-time-picker'?times.disabledSeconds:undefined" :options="node.tag==='el-cascader'?options:undefined" :http-request="node.tag==='el-upload'?upload:undefined">
<template v-if="node.tag==='el-select'"><el-option v-for="option in options" :key="text(option.value)" :label="text(option.label)" :value="option.value" /></template>
<template v-else-if="node.tag==='el-radio-group'||node.tag==='el-checkbox-group'"><component :is="node.tag==='el-radio-group'?(node.optionType==='button'?'el-radio-button':'el-radio'):(node.optionType==='button'?'el-checkbox-button':'el-checkbox')" v-for="option in options" :key="text(option.value)" :label="option.value" :value="option.value" :border="node.border">{{option.label}}</component></template>
<template v-else-if="node.tag==='el-upload'||node.tag==='el-button'">{{text(node.buttonText)||node.label}}</template>
<template v-if="node.prepend" #prepend>{{node.prepend}}</template><template v-if="node.append" #append>{{node.append}}</template>
</component><el-button v-if="node.tag==='el-upload'&&node['auto-upload']===false" @click="control?.submit?.()">{{s.t('admin.upload')}}</el-button></template>
