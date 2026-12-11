<script setup lang="ts">
import { onMounted,ref } from 'vue';
import { useRoute } from 'vue-router';
import { hasAnyPermission } from '../../../utils/security';
import { useServices } from '../../../core/services';
import { createSystemUserApi } from '../../../api/admin/system/user';
import { identifier,text,type Entity } from '../../../types/admin';
import type { Id } from '../../../types';
import { errorText } from '../../../types';
import Pagination from '../../../components/Pagination.vue';
const s=useServices(),api=createSystemUserApi(s.http),route=useRoute(),user=ref<Entity>({}),roles=ref<Entity[]>([]),selected=ref<Id[]>([]),page=ref(1),limit=ref(10),error=ref(''),loading=ref(false);
onMounted(async()=>{loading.value=true;try{const result=await api.getAuthRole(identifier(route.params.userId));user.value=result.user??{};roles.value=result.roles??[];selected.value=roles.value.filter(row=>row.flag===true).map(row=>identifier(row.roleId));}catch(cause){error.value=errorText(cause);}finally{loading.value=false;}});
function toggle(role:Entity,value:boolean){const id=identifier(role.roleId);selected.value=value?[...new Set([...selected.value,id])]:selected.value.filter(item=>item!==id);}
async function save(){if(!hasAnyPermission(s.user.permissions,['system:user:edit']))return;try{await api.updateAuthRole({userId:user.value.userId,roleIds:selected.value.join(',')});s.ui.success(s.t('admin.saved'));s.tags.close(route.path);await s.router.push('/system/user');}catch(cause){error.value=errorText(cause);}}
</script>
<template><section class="page-card"><h1>{{s.t('admin.assignRoles')}}</h1><p>{{text(user.userName)}} · {{text(user.nickName)}}</p><el-alert v-if="error" :title="error" type="error" /><el-table v-loading="loading" :data="roles.slice((page-1)*limit,page*limit)" row-key="roleId"><el-table-column :label="s.t('admin.selectAll')" width="80"><template #default="{row}"><el-checkbox :model-value="selected.includes(row.roleId)" @update:model-value="toggle(row,Boolean($event))" /></template></el-table-column><el-table-column v-for="key in ['roleId','roleName','roleKey','createTime']" :key="key" :prop="key" :label="s.t('fields.'+key)" /></el-table><Pagination :total="roles.length" v-model:page="page" v-model:limit="limit" /><el-button type="primary" @click="save">{{s.t('app.save')}}</el-button><el-button @click="s.router.push('/system/user')">{{s.t('app.back')}}</el-button></section></template>
