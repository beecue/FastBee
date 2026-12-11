<script setup lang="ts">
import { ref,watch } from 'vue';
import { useServices } from '../../../core/services';
const props=defineProps<{modelValue:boolean;showFileName?:boolean}>(),emit=defineEmits<{'update:modelValue':[value:boolean];confirm:[value:{type:'file'|'dialog';fileName:string}]}>(),s=useServices(),type=ref<'file'|'dialog'>('file'),fileName=ref('Form.vue'),error=ref('');
watch(()=>props.modelValue,()=>{error.value='';});
function confirm(){if(props.showFileName&&!/^[^<>:"/\\|?*\u0000-\u001f]+\.vue$/.test(fileName.value)){error.value=s.t('admin.invalidFileName');return;}emit('confirm',{type:type.value,fileName:fileName.value});emit('update:modelValue',false);}
</script>
<template><el-dialog :model-value="modelValue" @update:model-value="emit('update:modelValue',$event)" :title="s.t('admin.codeType')" width="min(500px,94vw)"><el-radio-group v-model="type"><el-radio-button value="file">{{s.t('admin.fileForm')}}</el-radio-button><el-radio-button value="dialog">{{s.t('admin.dialogForm')}}</el-radio-button></el-radio-group><el-input v-if="showFileName" v-model="fileName" :placeholder="s.t('fields.fileName')" /><el-alert v-if="error" :title="error" type="error" /><template #footer><el-button @click="emit('update:modelValue',false)">{{s.t('app.cancel')}}</el-button><el-button type="primary" @click="confirm">{{s.t('app.confirm')}}</el-button></template></el-dialog></template>
