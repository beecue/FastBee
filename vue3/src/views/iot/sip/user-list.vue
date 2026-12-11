<script setup lang="ts">
import {useServices} from '../../../core/services';
import {useIotPage,quietHttp} from '../../../core/iot';
import {createToolApi} from '../../../api/iot/tool';
import type {Entity,Field} from '../../../types/admin';
import IotPicker from '../../../components/IotPicker.vue';
const emit=defineEmits<{userEvent:[user:Entity];cancel:[]}>(),s=useServices(),page=useIotPage(s,'system:user:list'),api=createToolApi(quietHttp(s.http));
const filters:Field[]=[{key:'phonenumber',label:'sipUi.phone',max:11}];
function select(rows:Entity[]){const row=rows[0];if(page.state.active&&page.allowed()&&row&&(row.status===undefined||String(row.status)==='0'))emit('userEvent',{...row});}
defineExpose({select});
</script>
<template><IotPicker title="iot.selectUser" pk="userId" name-key="userName" permission="system:user:list" :list="api.listUser" :query="{pageNum:1,pageSize:10,userName:null,phonenumber:null,status:'0',deptId:null}" :filters="filters" :selectable="row=>row.status===undefined||String(row.status)==='0'" @select="select" @cancel="emit('cancel')"><el-table-column prop="phonenumber" :label="s.t('sipUi.phone')"/><el-table-column prop="nickName" :label="s.t('fields.nickName')"/><el-table-column prop="createTime" :label="s.t('sipUi.createTime')"/></IotPicker></template>
