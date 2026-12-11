<script setup lang="ts">
import { ref,watch } from 'vue';
import { useServices } from '../../../core/services';
import type { Entity } from '../../../types/admin';
const props=defineProps<{modelValue:boolean}>(),emit=defineEmits<{'update:modelValue':[value:boolean];confirm:[value:Entity]}>(),s=useServices(),label=ref(''),value=ref(''),dataType=ref('string'),error=ref('');
watch(()=>props.modelValue,open=>{if(open){label.value='';value.value='';error.value='';}});
function save(){if(!label.value||!value.value||(dataType.value==='number'&&!Number.isFinite(Number(value.value)))){error.value=s.t('validation.required');return;}emit('confirm',{label:label.value,value:dataType.value==='number'?Number(value.value):value.value,children:[]});emit('update:modelValue',false);}
</script>
<template><el-dialog :model-value="modelValue" @update:model-value="emit('update:modelValue',$event)" :title="s.t('admin.addNode')" width="min(500px,95vw)"><el-input v-model="label" :placeholder="s.t('fields.label')" /><el-input v-model="value" :placeholder="s.t('fields.value')" /><el-select v-model="dataType"><el-option value="string" :label="s.t('admin.text')" /><el-option value="number" :label="s.t('admin.number')" /></el-select><el-alert v-if="error" :title="error" type="error" /><template #footer><el-button @click="emit('update:modelValue',false)">{{s.t('app.cancel')}}</el-button><el-button type="primary" @click="save">{{s.t('app.confirm')}}</el-button></template></el-dialog></template>
