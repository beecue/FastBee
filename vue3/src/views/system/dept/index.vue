<script setup lang="ts">
import { reactive,watch,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList,treeRows,treeChoices } from '../../../core/admin';
import { createSystemDeptApi } from '../../../api/admin/system/dept';
import { entity,entities,identifier,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createSystemDeptApi(s.http);
const model=createAdminList(s,{"title":"admin.dept","pk":"deptId","permission":"system:dept","filters":[{"key":"deptName","label":"fields.deptName"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"}],"fields":[{"key":"parentId","label":"fields.parentId","kind":"tree","required":true},{"key":"deptName","label":"fields.deptName","required":true,"max":30},{"key":"orderNum","label":"fields.orderNum","kind":"number","required":true},{"key":"leader","label":"fields.leader"},{"key":"phone","label":"fields.phone","validate":value=>!value||/^1[3-9]\d{9}$/.test(String(value))},{"key":"email","label":"fields.email","validate":value=>!value||/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(String(value))},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"}],"defaults":{"parentId":0,"orderNum":0,"status":"0"},"columns":[{"key":"deptName","label":"fields.deptName"},{"key":"orderNum","label":"fields.orderNum"},{"key":"status","label":"fields.status","dict":"sys_normal_disable"},{"key":"createTime","label":"fields.createTime"}],"dates":false,"paged":false,"treeParent":"parentId", list:api.listDept,fetch:id=>api.getDept(id),add:api.addDept,update:api.updateDept,remove:api.delDept});

const options=reactive<Record<string,Entity[]>>({parentId:[]});
watch(()=>model.state.open,async open=>{if(!open)return;try{const result=model.state.form.deptId?await api.listDeptExcludeChild(identifier(model.state.form.deptId)):await api.listDept({});const rows=treeRows(entities(result.data??result.rows),'deptId');options.parentId=[{id:0,label:s.t('admin.root'),children:treeChoices(rows,'deptId','deptName')}];}catch(error){model.state.formError=errorText(error);}});
async function addChild(row:Entity){await model.edit();model.state.form.parentId=row.deptId;}
</script>
<template><AdminGrid :model="model" :options="options"><template #actions="{row}"><el-button v-if="model.permitted('add')" link type="primary" @click="addChild(row)">{{s.t('admin.addChild')}}</el-button></template></AdminGrid></template>
