<script setup lang="ts">
import EditorSection from '../../../components/EditorSection.vue';
import { Lock } from '@element-plus/icons-vue';
import EditorDrawer from '../../../components/EditorDrawer.vue';
import { reactive,ref,watch } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createSystemRoleApi } from '../../../api/admin/system/role';
import { createSystemMenuApi } from '../../../api/admin/system/menu';
import { entities,entity,identifier,ids,text,type Entity,type Field } from '../../../types/admin';
import { errorText } from '../../../types';
import type { Id } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
import PermissionTree from '../../../components/PermissionTree.vue';
const s=useServices(),api=createSystemRoleApi(s.http),menuApi=createSystemMenuApi(s.http),menuNodes=ref<Entity[]>([]),menuIds=ref<Id[]>([]),scopeOpen=ref(false),scope=reactive<Entity>({}),deptNodes=ref<Entity[]>([]),deptIds=ref<Id[]>([]);
const f=(key:string,extra:Partial<Field>={}):Field=>({key,label:'fields.'+key,...extra});
const menuReady=ref(false),menuTree=ref<InstanceType<typeof PermissionTree>>(),deptTree=ref<InstanceType<typeof PermissionTree>>();
const withMenus=(data:Entity)=>{if(!menuReady.value||!menuTree.value)throw Error(s.t('admin.permissionsUnavailable'));return {...data,menuIds:menuTree.value.getSubmitKeys()};};
const model=createAdminList(s,{title:'admin.role',pk:'roleId',protectAdmin:true,permission:'system:role',dates:true,list:api.listRole,fetch:api.getRole,add:data=>api.addRole(withMenus(data)),update:data=>api.updateRole(withMenus(data)),remove:api.delRole,exportUrl:'/system/role/export',defaults:{roleSort:0,status:'0',menuIds:[],deptIds:[],menuCheckStrictly:true,deptCheckStrictly:true},filters:[f('roleName'),f('roleKey'),f('status',{kind:'select',dict:'sys_normal_disable'})],columns:['roleId','roleName','roleKey','roleSort','status','createTime'].map(key=>({key,label:'fields.'+key})),fields:[f('roleName',{required:true,max:30}),f('roleKey',{required:true,max:100}),f('roleSort',{kind:'number',required:true}),f('status',{kind:'select',dict:'sys_normal_disable'}),f('remark',{kind:'textarea'})]});
watch(()=>model.state.open,async open=>{menuReady.value=false;if(!open)return;const epoch=s.user.epoch,editingId=model.state.form.roleId;menuIds.value=[];menuNodes.value=[];try{const roleId=model.state.form.roleId,result=roleId?await menuApi.roleMenuTreeselect(identifier(roleId)):await menuApi.treeselect();if(!model.state.open||epoch!==s.user.epoch||editingId!==model.state.form.roleId)return;menuReady.value=true;menuNodes.value=result.menus??entities(result.data);menuIds.value=result.checkedKeys??[];}catch(error){model.state.formError=errorText(error);}});
async function editScope(row:Entity){try{if(!model.permitted('edit'))return;const [record,tree]=await Promise.all([api.getRole(identifier(row.roleId)),api.deptTreeSelect(identifier(row.roleId))]);Object.keys(scope).forEach(key=>delete scope[key]);Object.assign(scope,entity(record.data));deptNodes.value=tree.depts??entities(tree.data);deptIds.value=tree.checkedKeys??[];scopeOpen.value=true;}catch(error){s.ui.error(errorText(error));}}
async function saveScope(){if(await model.act('edit',()=>{if(scope.dataScope==='2'&&!deptTree.value)throw Error(s.t('admin.permissionsUnavailable'));return api.dataScope({...scope,deptIds:scope.dataScope==='2'?deptTree.value!.getSubmitKeys():[]});}))scopeOpen.value=false;}
async function status(row:Entity){await model.act('edit',()=>api.changeRoleStatus(identifier(row.roleId),row.status==='0'?'1':'0'),true);}
</script>
<template><AdminGrid :model="model"><template #form="{form}">
  <EditorSection :icon="Lock">{{ s.t('editorUi.permissions') }}</EditorSection>
  <PermissionTree class="editor-permissions"  ref="menuTree" v-model="menuIds" :nodes="menuNodes" :linked="form.menuCheckStrictly===true" @update:linked="form.menuCheckStrictly=$event" /></template><template #actions="{row}"><el-button v-if="model.permitted('edit')&&String(row.roleId)!=='1'" link @click="editScope(row)">{{s.t('admin.dataScope')}}</el-button><el-button v-if="model.permitted('edit')&&String(row.roleId)!=='1'" link @click="s.router.push('/system/role-auth/user/'+row.roleId)">{{s.t('admin.assignUsers')}}</el-button></template><template #column-status="{row}"><el-button :disabled="!model.permitted('edit')||String(row.roleId)==='1'" link @click="status(row)">{{s.t(row.status==='0'?'admin.enabled':'admin.disabled')}}</el-button></template></AdminGrid>
<EditorDrawer :size="600" v-model="scopeOpen" :title="s.t('admin.dataScope')"><p class="editor-notice">{{text(scope.roleName)}} · {{text(scope.roleKey)}}</p><el-form label-position="top"><el-form-item :label="s.t('admin.dataScope')"><el-select :model-value="text(scope.dataScope)" @update:model-value="scope.dataScope=$event"><el-option v-for="value in ['1','2','3','4','5']" :key="value" :value="value" :label="s.t('admin.scope'+value)" /></el-select></el-form-item></el-form><PermissionTree class="editor-permissions" ref="deptTree" v-if="scope.dataScope==='2'" v-model="deptIds" :nodes="deptNodes" :linked="scope.deptCheckStrictly===true" @update:linked="scope.deptCheckStrictly=$event" /><template #footer><el-button @click="scopeOpen=false">{{s.t('app.cancel')}}</el-button><el-button type="primary" @click="saveScope">{{s.t('app.save')}}</el-button></template></EditorDrawer></template>
