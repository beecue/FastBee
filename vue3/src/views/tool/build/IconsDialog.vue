<script setup lang="ts">
import {ref,watch} from 'vue';
import {useServices} from '../../../core/services';
import IconSelect from '../../../components/IconSelect/index.vue';
const props=defineProps<{modelValue:boolean;activeIcon?:string}>(),emit=defineEmits<{'update:modelValue':[value:boolean];select:[value:string]}>(),s=useServices(),picker=ref<InstanceType<typeof IconSelect>>();
function close(){emit('update:modelValue',false);}
function select(name:string){if(!props.modelValue)return;emit('select',name);close();}
watch(()=>props.modelValue,open=>{if(open)picker.value?.reset();});
</script>
<template><el-dialog append-to-body :model-value="modelValue" @update:model-value="emit('update:modelValue',$event)" :title="s.t('fields.icon')" width="min(900px,96vw)" destroy-on-close><IconSelect ref="picker" :active-icon="activeIcon" @selected="select" @cancel="close"/></el-dialog></template>
