<script setup lang="ts">
import { ref } from 'vue';
import { useRoute } from 'vue-router';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createSystemRoleApi } from '../../../api/admin/system/role';
import { identifier,type Entity } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
import SelectUser from './selectUser.vue';
const s=useServices(),route=useRoute(),roleId=identifier(route.params.roleId),api=createSystemRoleApi(s.http),picker=ref<InstanceType<typeof SelectUser>>();
const model=createAdminList(s,{title:'admin.assignUsers',pk:'userId',permission:'system:role',listPermission:'system:role:list',list:api.allocatedUserList,query:{roleId},filters:['userName','phonenumber'].map(key=>({key,label:'fields.'+key})),columns:['userName','nickName','email','phonenumber','status','createTime'].map(key=>({key,label:'fields.'+key}))});
async function cancel(row?:Entity){await model.act('remove',()=>row?api.authUserCancel({roleId,userId:row.userId}):api.authUserCancelAll({roleId,userIds:model.state.selected.join(',')}),true);}
</script>
<template><AdminGrid :model="model"><template #toolbar><el-button v-if="model.permitted('add')" type="primary" @click="picker?.show()">{{s.t('admin.add')}}</el-button><el-button v-if="model.permitted('remove')" :disabled="!model.state.selected.length" @click="cancel()">{{s.t('admin.cancelAuthorization')}}</el-button><el-button @click="s.router.push('/system/role')">{{s.t('app.back')}}</el-button></template><template #actions="{row}"><el-button v-if="model.permitted('remove')" link @click="cancel(row)">{{s.t('admin.cancelAuthorization')}}</el-button></template></AdminGrid><SelectUser ref="picker" :role-id="roleId" @ok="model.load" /></template>
