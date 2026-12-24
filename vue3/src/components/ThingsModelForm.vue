<script setup lang="ts">
import EditorSection from './EditorSection.vue';
import { Document, Operation } from '@element-plus/icons-vue';
import {computed,watch} from 'vue';import {useServices} from '../core/services';import AdminFields from './AdminFields.vue';import ThingsSpecEditor from './ThingsSpecEditor.vue';import type {Entity,Field} from '../types/admin';
const props=defineProps<{form:Entity;nameKey:'modelName'|'templateName';readonly?:boolean}>(),s=useServices();
const fields=computed<Field[]>(()=>[{key:props.nameKey,label:'iot.field.name',required:true,max:64},{key:'identifier',label:'iot.field.identifier',required:true,max:32},{key:'modelOrder',label:'iot.field.modelOrder',kind:'number'},{key:'type',label:'iot.field.type',kind:'select',valueType:'number',choices:[1,2,3].map(value=>({value,label:'',labelKey:'iot.modelType.'+value}))},...['isChart','isMonitor','isReadonly','isHistory','isSharePerm'].map(key=>({key,label:'iot.field.'+key,kind:'select' as const,valueType:'number' as const,choices:[{value:0,label:'',labelKey:'iot.no'},{value:1,label:'',labelKey:'iot.yes'}]})),{key:'formula',label:'iot.field.formula'},{key:'remark',label:'fields.remark',kind:'textarea'}]);
watch(()=>props.form.type,value=>{if(props.readonly)return;const type=Number(value);props.form.isHistory=1;if(type===1){props.form.isChart=1;props.form.isMonitor=1;props.form.isReadonly=1;props.form.isSharePerm=1;props.form.datatype='integer';}else if(type===2){props.form.isChart=0;props.form.isMonitor=0;props.form.isReadonly=0;props.form.isSharePerm=1;}else if(type===3){props.form.isChart=0;props.form.isMonitor=0;props.form.isReadonly=1;props.form.isSharePerm=0;}});watch(()=>props.form.isChart,value=>{if(Number(value)===0)props.form.isMonitor=0;else if(Number(value)===1)props.form.isReadonly=1;});watch(()=>props.form.isMonitor,value=>{if(Number(value)===1){props.form.isReadonly=1;props.form.isChart=1;}});watch(()=>props.form.isReadonly,value=>{if(Number(value)===0){props.form.isMonitor=0;props.form.isChart=0;}});
</script>

<template>
  <fieldset :disabled="readonly">
    <section class="editor-group">
      <EditorSection :icon="Document">{{ s.t('admin.basicInfo') }}</EditorSection>
      <AdminFields :model="form" :fields="fields"/>
    </section>
    <section class="editor-group">
      <EditorSection :icon="Operation">{{ s.t('editorUi.specs') }}</EditorSection>
      <ThingsSpecEditor :form="form" :readonly="readonly"/>
    </section>
  </fieldset>
</template>
<style scoped>fieldset { padding:0; border:0; margin:0; min-width:0 }</style>
