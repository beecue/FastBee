<script setup lang="ts">
import { computed,watch } from 'vue';
import { useServices } from '../../../core/services';
import { entities,text,type Entity,type Field } from '../../../types/admin';
import AdminFields from '../../../components/AdminFields.vue';
const props=defineProps<{info:Entity;tables:Entity[];menus:Entity[]}>(),s=useServices();
const fields=computed<Field[]>(()=>[
 {key:'tplCategory',label:'fields.tplCategory',kind:'select',required:true,choices:['crud','tree','sub'].map(value=>({value,label:s.t('admin.tpl'+value)}))},
 {key:'tplWebType',label:'fields.tplWebType',readonly:true},
 ...['packageName','moduleName','businessName','functionName'].map(key=>({key,label:'fields.'+key,required:true})),
 {key:'genType',label:'fields.genType',kind:'select',choices:[{value:'0',label:s.t('admin.download')},{value:'1',label:s.t('admin.customPath')}]},
 {key:'parentMenuId',label:'fields.parentMenuId',kind:'tree'},
 {key:'genPath',label:'fields.genPath',required:true,hidden:form=>form.genType!=='1'},
 ...['treeCode','treeParentCode','treeName'].map((key):Field=>({key,label:'fields.'+key,kind:'select',required:true,hidden:form=>form.tplCategory!=='tree',choices:entities(props.info.columns).map(column=>({value:text(column.columnName),label:text(column.columnComment)+' · '+text(column.columnName)}))})),
 {key:'subTableName',label:'fields.subTableName',kind:'select',required:true,hidden:form=>form.tplCategory!=='sub',choices:props.tables.filter(table=>table.tableName!==props.info.tableName).map(table=>({value:text(table.tableName),label:text(table.tableName)+' · '+text(table.tableComment)}))},
 {key:'subTableFkName',label:'fields.subTableFkName',kind:'select',required:true,hidden:form=>form.tplCategory!=='sub',choices:entities(props.tables.find(table=>table.tableName===props.info.subTableName)?.columns).map(column=>({value:text(column.columnName),label:text(column.columnName)}))},
]);
watch(()=>props.info.subTableName,(value,previous)=>{if(previous&&value!==previous)props.info.subTableFkName='';});
function validate(info:Entity){return fields.value.filter(field=>!field.hidden?.(info)).every(field=>!field.required||text(info[field.key]).trim());}
defineExpose({validate});
</script>
<template><div class="console-editor-form"><AdminFields :model="info" :fields="fields" :options="{parentMenuId:menus}" /></div></template>
