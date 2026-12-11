<script setup lang="ts">
import { reactive,watch,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList,treeRows,treeChoices } from '../../../core/admin';
import { createSystemConfigApi } from '../../../api/admin/system/config';
import { entity,entities,identifier,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createSystemConfigApi(s.http);
const model=createAdminList(s,{"title":"admin.config","pk":"configId","permission":"system:config","filters":[{"key":"configName","label":"fields.configName"},{"key":"configKey","label":"fields.configKey"},{"key":"configType","label":"fields.configType","kind":"select","dict":"sys_yes_no"}],"fields":[{"key":"configName","label":"fields.configName","required":true,"max":100},{"key":"configKey","label":"fields.configKey","required":true,"max":100},{"key":"configValue","label":"fields.configValue","required":true,"max":500},{"key":"configType","label":"fields.configType","kind":"select","dict":"sys_yes_no"},{"key":"remark","label":"fields.remark","kind":"textarea"}],"defaults":{"configType":"Y"},"columns":[{"key":"configId","label":"fields.configId"},{"key":"configName","label":"fields.configName"},{"key":"configKey","label":"fields.configKey"},{"key":"configValue","label":"fields.configValue"},{"key":"configType","label":"fields.configType","dict":"sys_yes_no"},{"key":"createTime","label":"fields.createTime"},{"key":"remark","label":"fields.remark"}],"dates":true,"exportUrl":"/system/config/export", list:api.listConfig,fetch:id=>api.getConfig(id),add:api.addConfig,update:api.updateConfig,remove:api.delConfig});

</script>
<template><AdminGrid :model="model"><template #toolbar><el-button v-if="model.permitted('remove')" @click="model.act('remove',()=>api.refreshCache(),true)">{{s.t('admin.refreshCache')}}</el-button></template></AdminGrid></template>
