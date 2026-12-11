<script setup lang="ts">
import { ref } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createSystemRoleApi } from '../../../api/admin/system/role';
import type { Id } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
const props=defineProps<{roleId:Id}>(),emit=defineEmits<{ok:[]}>(),s=useServices(),api=createSystemRoleApi(s.http),visible=ref(false);
const model=createAdminList(s,{title:'admin.selectUsers',pk:'userId',permission:'system:role',listPermission:'system:role:list',list:api.unallocatedUserList,query:{roleId:props.roleId},filters:['userName','phonenumber'].map(key=>({key,label:'fields.'+key})),columns:['userName','nickName','email','phonenumber','status','createTime'].map(key=>({key,label:'fields.'+key}))});
async function show(){model.state.query.roleId=props.roleId;visible.value=true;await model.load();}
async function save(){if(!model.state.selected.length)return;if(await model.act('add',()=>api.authUserSelectAll({roleId:props.roleId,userIds:model.state.selected.join(',')}),true,false)){visible.value=false;emit('ok');}}
defineExpose({show});
</script>
<template><el-dialog v-model="visible" :title="s.t('admin.selectUsers')" width="min(1100px,96vw)"><AdminGrid :model="model" manual-load /><template #footer><el-button @click="visible=false">{{s.t('app.cancel')}}</el-button><el-button :disabled="!model.state.selected.length" type="primary" @click="save">{{s.t('app.save')}}</el-button></template></el-dialog></template>
