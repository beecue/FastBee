<script setup lang="ts">
import EditorSection from './EditorSection.vue';
import { Timer } from '@element-plus/icons-vue';
import { ref,computed,watch } from 'vue';
import { useServices } from '../core/services';
import { nextQuartzTimes,validateQuartz } from '../core/quartz';
const props=defineProps<{modelValue:string}>(),emit=defineEmits<{'update:modelValue':[value:string]}>(),s=useServices(),parts=ref(['*','*','*','*','*','?','*']);
const names=['second','minute','hour','day','month','week','year'],expression=computed(()=>parts.value.join(' ')),valid=computed(()=>validateQuartz(expression.value)),next=computed(()=>nextQuartzTimes(expression.value));
watch(()=>props.modelValue,value=>{const values=value.trim().split(/\s+/);if(values.length===6)values.push('*');if(values.length===7)parts.value=values;},{immediate:true});
function apply(){if(valid.value)emit('update:modelValue',expression.value);}
function reset(){parts.value=['*','*','*','*','*','?','*'];}
</script>
<template><section class="cron-editor"><EditorSection :icon="Timer">{{s.t('admin.cronEditor')}}</EditorSection><div class="cron-fields"><el-form-item label-position="top" v-for="(name,index) in names" :key="name" :label="s.t('admin.'+name)"><el-input v-model="parts[index]" /><el-select v-model="parts[index]" allow-create filterable><el-option v-for="value in index===3?['*','?','1','1-5','1/2','L','LW','15W']:index===5?['?','*','1-5','6L','2#3']:['*','0','1','1-5','*/5']" :key="value" :value="value" :label="value" /></el-select></el-form-item></div><p class="cron-expression">{{expression}}</p><el-alert v-if="!valid" :title="s.t('admin.invalidCron')" type="error" :closable="false" /><ol><li v-for="value in next" :key="value.getTime()">{{value.toLocaleString(s.preferences.language)}}</li></ol><el-button :disabled="!valid" @click="apply">{{s.t('app.confirm')}}</el-button><el-button @click="reset">{{s.t('admin.reset')}}</el-button></section></template>
<style scoped>.cron-fields{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}.cron-fields .el-form-item{min-width:0;margin:0}.cron-fields :deep(.el-form-item__content){gap:6px}.cron-expression{font-family:monospace;overflow-wrap:anywhere}@media(max-width:768px){.cron-fields{grid-template-columns:repeat(2,minmax(0,1fr))}}</style>
