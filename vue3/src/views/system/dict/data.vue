<script setup lang="ts">
import { reactive,watch,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList,treeRows,treeChoices } from '../../../core/admin';
import { createSystemDictDataApi } from '../../../api/admin/system/dict/data';
import { entity,entities,identifier,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
import { useRoute } from 'vue-router';
import { createSystemDictTypeApi } from '../../../api/admin/system/dict/type';
const s=useServices(),api=createSystemDictDataApi(s.http);
async function writeData(data:Entity,update=false){const result=await(update?api.updateData(data):api.addData(data));s.invalidateDictionary(String(data.dictType));return result;}
async function removeData(ids:string){const selected=new Set(ids.split(',')),affected=new Set(model.state.rows.filter(row=>selected.has(String(row.dictCode))).map(row=>String(row.dictType??model.state.query.dictType)));const result=await api.delData(ids);s.invalidateDictionary(...affected);return result;}
const model=createAdminList(s,{"title":"admin.dictData","pk":"dictCode","permission":"system:dict","filters":[{"key":"dictType","label":"fields.dictType","kind":"select"},{"key":"dictLabel","label":"fields.dictLabel"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"}],"fields":[{"key":"dictType","label":"fields.dictType","required":true,"readonly":true},{"key":"dictLabel","label":"fields.dictLabel","required":true,"max":100},{"key":"dictValue","label":"fields.dictValue","required":true,"max":100},{"key":"cssClass","label":"fields.cssClass"},{"key":"dictSort","label":"fields.dictSort","kind":"number","required":true},{"key":"listClass","label":"fields.listClass","kind":"select","choices":[{"value":"default","label":"default"},{"value":"primary","label":"primary"},{"value":"success","label":"success"},{"value":"info","label":"info"},{"value":"warning","label":"warning"},{"value":"danger","label":"danger"}]},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"},{"key":"remark","label":"fields.remark","kind":"textarea"}],"defaults":{"dictSort":0,"status":"0","listClass":"default"},"columns":[{"key":"dictCode","label":"fields.dictCode"},{"key":"dictLabel","label":"fields.dictLabel"},{"key":"dictValue","label":"fields.dictValue"},{"key":"dictSort","label":"fields.dictSort"},{"key":"status","label":"fields.status","dict":"sys_normal_disable"},{"key":"remark","label":"fields.remark"},{"key":"createTime","label":"fields.createTime"}],"dates":false,"exportUrl":"/system/dict/data/export", list:api.listData,validateQuery(query){if(!String(query.dictType??'').trim())throw Error(s.t('validation.required'));},fetch:id=>api.getData(id),add:data=>writeData(data),update:data=>writeData(data,true),remove:removeData,initialize(_result,form){if(!model.state.editing)form.dictType=model.state.query.dictType;}});

const route=useRoute(),types=createSystemDictTypeApi(s.http),options=reactive<Record<string,Entity[]>>({dictType:[]});
onMounted(async()=>{try{const [kind,choices]=await Promise.all([types.getType(identifier(route.params.dictId)),types.optionselect()]);model.state.query.dictType=entity(kind.data).dictType;model.definition.query={dictType:model.state.query.dictType};model.definition.defaults={...model.definition.defaults,dictType:model.state.query.dictType};options.dictType=entities(choices.data).map(row=>({id:row.dictType,label:row.dictName}));await model.load();}catch(error){model.state.error=errorText(error);}});
</script>
<template><AdminGrid :model="model" :options="options" manual-load></AdminGrid></template>
