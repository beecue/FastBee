<script setup lang="ts">
import { reactive,ref } from 'vue';
import type { ElForm } from 'element-plus';
import { useServices } from '../core/services';
import { designerRules,flattenDesigner,cloneJson,type DesignerNode } from '../core/designer';
import type { Entity } from '../types/admin';
import DesignerFormNodes from './DesignerFormNodes.vue';
const props=defineProps<{nodes:DesignerNode[];settings:Entity;model?:Entity;rules?:ReturnType<typeof designerRules>}>(),emit=defineEmits<{submit:[value:Entity]}>(),s=useServices(),form=ref<InstanceType<typeof ElForm>>(),model=props.model??reactive<Entity>(Object.fromEntries(flattenDesigner(props.nodes).map(node=>[node.vModel,cloneJson(node.defaultValue??'')]))),rules=props.rules??designerRules(props.nodes,s.t);
defineExpose({model,submit,reset:()=>form.value?.resetFields()});
async function submit(){try{if(await form.value?.validate())emit('submit',cloneJson(model));}catch{/* 由表单逐项显示校验错误。 */}}
</script>
<template><el-form ref="form" :model="model" :rules="rules" :label-position="settings.labelPosition as 'left'|'right'|'top'" :label-width="Number(settings.labelWidth??100)" :disabled="settings.disabled===true" :size="settings.size as 'default'|'small'|'large'"><DesignerFormNodes :nodes="nodes" :model="model" :gutter="Number(settings.gutter??16)" /><div v-if="settings.formBtns!==false"><el-button type="primary" @click="submit">{{s.t('app.confirm')}}</el-button><el-button @click="form?.resetFields()">{{s.t('admin.reset')}}</el-button></div></el-form></template>
