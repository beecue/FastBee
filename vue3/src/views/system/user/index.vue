<script setup lang="ts">
import { computed, reactive,onMounted,ref,watch } from 'vue';
import { Download, OfficeBuilding, Search, Upload } from '@element-plus/icons-vue';
import type { ElTree } from 'element-plus';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createSystemUserApi } from '../../../api/admin/system/user';
import { createSystemConfigApi } from '../../../api/admin/system/config';
import { entities,identifier,text,type Entity,type Field } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createSystemUserApi(s.http),options=reactive<Record<string,Entity[]>>({deptId:[],postIds:[],roleIds:[]}),importOpen=ref(false),updateSupport=ref(false),file=ref<File>(),importing=ref(false),importResult=ref(''),deptFilter=ref('');
const deptTree=ref<InstanceType<typeof ElTree>>();
watch(deptFilter,value=>deptTree.value?.filter(value));
let initialPassword='';
const field=(key:string,extra:Partial<Field>={}):Field=>({key,label:'fields.'+key,...extra});
const model=createAdminList(s,{title:'admin.user',pk:'userId',protectAdmin:true,permission:'system:user',dates:true,list:api.listUser,fetch:api.getUser,fetchOnAdd:true,add:api.addUser,update:api.updateUser,remove:api.delUser,exportUrl:'/system/user/export',defaults:{status:'0',sex:'0',roleIds:[],postIds:[]},
 filters:[field('userName'),field('phonenumber'),field('status',{kind:'select',dict:'sys_normal_disable'})],
 columns:['userId','userName','nickName','dept.deptName','phonenumber','status','createTime'].map(key=>({key,label:'fields.'+key,dict:key==='status'?'sys_normal_disable':undefined})),
 fields:[field('nickName',{required:true,max:30}),field('deptId',{kind:'tree'}),field('phonenumber',{validate:value=>!value||/^1[3-9]\d{9}$/.test(text(value))}),field('email',{max:50,validate:value=>!value||/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(text(value))}),field('userName',{required:true,min:2,max:20,hidden:form=>!!form.userId}),field('password',{kind:'password',required:true,min:5,max:20,hidden:form=>!!form.userId}),field('sex',{kind:'select',dict:'sys_user_sex'}),field('status',{kind:'select',dict:'sys_normal_disable'}),field('postIds',{kind:'select',multiple:true}),field('roleIds',{kind:'select',multiple:true}),field('remark',{kind:'textarea'})],
 initialize(result,form){options.postIds=result.posts??[];options.roleIds=result.roles??[];form.postIds=result.postIds??[];form.roleIds=result.roleIds??[];form.password=form.userId?'':initialPassword;},
});
onMounted(async()=>{try{const [tree,password]=await Promise.all([api.deptTreeSelect(),createSystemConfigApi(s.http).getConfigKey('sys.user.initPassword')]);options.deptId=entities(tree.data);initialPassword=password.msg??text(password.data);}catch{/* 列表独立保留，配置失败不捏造密码。 */}});
function chooseFile(event:Event){file.value=(event.target as HTMLInputElement).files?.[0];importResult.value='';}
async function importUsers(){if(importing.value||!file.value)return;const upload=file.value;if(!/\.(xlsx?|xls)$/i.test(upload.name)||upload.size>5*1024*1024){s.ui.error(s.t('admin.invalidWorkbook'));return;}importing.value=true;try{const data=new FormData();data.append('file',upload);const success=await model.act('import',async()=>{const result=await s.http.request<{code:number;msg?:string}>({url:'/system/user/importData',method:'POST',params:{updateSupport:updateSupport.value},data});importResult.value=result.msg??s.t('admin.saved');},true);if(success)file.value=undefined;}finally{importing.value=false;}}
async function resetPassword(row:Entity){if(!model.permitted('resetPwd'))return;const value=await s.prompt(s.t('admin.resetPassword'));if(value===undefined)return;if(value.length<5||value.length>20){s.ui.error(s.t('validation.registerPasswordLength'));return;}await model.act('resetPwd',()=>api.resetUserPwd(identifier(row.userId),value));}
async function status(row:Entity){await model.act('edit',()=>api.changeUserStatus(identifier(row.userId),row.status==='0'?'1':'0'),true);}
const department = computed(() => {
  const id = model.state.query.deptId;
  return typeof id === 'string' || typeof id === 'number' ? id : undefined;
});
function deptClick(row: Entity) {
  model.state.query.deptId = row.id;
  model.search();
}
function clearDepartment() {
  deptFilter.value = '';
  if (department.value !== undefined) {
    delete model.state.query.deptId;
    model.search();
  }
}
</script>
<template>
  <div class="user-workspace">
    <aside class="page-card dept-tree" :aria-label="s.t('profileUi.departments')">
      <h2><OfficeBuilding aria-hidden="true" />{{ s.t('profileUi.departments') }}</h2>
      <el-input v-model="deptFilter" :prefix-icon="Search" :placeholder="s.t('fields.deptName')"
                :aria-label="s.t('fields.deptName')" clearable />
      <button type="button" class="all-depts" :aria-pressed="department === undefined" @click="clearDepartment">
        {{ s.t('profileUi.allDepartments') }}
      </button>
      <div class="tree-scroll">
        <el-tree ref="deptTree" :data="options.deptId" node-key="id" :props="{ label:'label', children:'children' }"
                 :filter-node-method="(value:string,row:Entity) => !value || text(row.label).includes(value)"
                 :current-node-key="department" highlight-current default-expand-all @node-click="deptClick" />
      </div>
    </aside>
    <AdminGrid :model="model" :options="options">
      <template #toolbar>
        <el-button v-if="model.permitted('import')" :icon="Upload" @click="importOpen=true">{{ s.t('admin.import') }}</el-button>
      </template>
      <template #actions="{ row }">
        <el-button v-if="model.permitted('resetPwd') && String(row.userId) !== '1'" link @click="resetPassword(row)">
          {{ s.t('admin.resetPassword') }}
        </el-button>
        <el-button v-if="model.permitted('edit') && String(row.userId) !== '1'" link @click="s.router.push('/system/user-auth/role/'+row.userId)">
          {{ s.t('admin.assignRoles') }}
        </el-button>
      </template>
      <template #column-status="{ row }">
        <el-button :disabled="!model.permitted('edit') || String(row.userId) === '1'" link
                   :type="row.status === '0' ? 'success' : 'danger'" @click="status(row)">
          {{ s.t(row.status === '0' ? 'admin.enabled' : 'admin.disabled') }}
        </el-button>
      </template>
    </AdminGrid>
  </div>
  <el-dialog v-model="importOpen" :title="s.t('admin.import')" width="min(600px,94vw)">
    <div class="import-options">
      <el-checkbox v-model="updateSupport">{{ s.t('admin.updateExisting') }}</el-checkbox>
      <input type="file" accept=".xlsx,.xls" :aria-label="s.t('admin.import')" @change="chooseFile" />
      <p v-if="importResult" class="import-result">{{ importResult }}</p>
      <el-button :icon="Download" @click="model.act('import',()=>s.http.download('/system/user/importTemplate',{},'users-template.xlsx'),false,false)">
        {{ s.t('admin.template') }}
      </el-button>
    </div>
    <template #footer>
      <el-button :disabled="!file" :loading="importing" type="primary" @click="importUsers">{{ s.t('admin.import') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.user-workspace {
  display:grid;
  min-width:0;
  grid-template-columns:clamp(204px,19%,260px) minmax(0,1fr);
  align-content:start;
  gap:12px;
}
/* 共用 AdminGrid 的标题、筛选、表格，标题横跨部门树和列表。 */
.user-workspace :deep(.admin-page) { display:contents }
.user-workspace :deep(.admin-page > .page-heading) { grid-column:1/-1; grid-row:1; min-width:0 }
.user-workspace :deep(.admin-page > .filter-panel),
.user-workspace :deep(.admin-page > .table-panel) { grid-column:2; min-width:0 }
.user-workspace .dept-tree {
  grid-row:2/4;
  align-self:start;
  min-width:0;
  padding:12px;
}
.dept-tree h2 { display:flex; align-items:center; gap:8px; margin:0 0 10px; font-size:14px }
.dept-tree h2 svg { width:17px; height:17px; color:var(--fb-accent) }
.all-depts {
  display:block;
  background:transparent;
  color:var(--fb-ink);
  text-align:left;
  font:inherit;
  font-size:13px;
  line-height:34px;
  cursor:pointer;
  width:100%;
  border:0;
  border-radius:6px;
  padding:0 10px;
  margin:10px 0 4px;
}
.tree-scroll { max-height:max(240px,calc(100dvh - 322px)); overflow:auto; scrollbar-width:thin }
.dept-tree :deep(.el-tree) { min-width:max-content; --el-tree-node-content-height:34px }
.dept-tree :deep(.el-tree-node__content) { border-radius:6px; padding-right:10px }
.dept-tree :deep(.el-tree-node__label) { font-size:13px }
.all-depts:hover { background:var(--fb-panel) }
.all-depts[aria-pressed=true], .dept-tree :deep(.el-tree-node.is-current > .el-tree-node__content) {
  background:var(--el-color-primary-light-9);
  color:var(--fb-accent);
  font-weight:600;
}
.import-options { display:grid; justify-items:start; grid-template-columns:minmax(0,1fr); gap:12px }
.import-options input { width:100%; padding:14px; border:1px dashed var(--fb-border); border-radius:8px; background:var(--fb-panel) }
.import-options input::file-selector-button { cursor:pointer; color:var(--fb-accent); border:none; background:transparent }
.import-result { white-space:pre-wrap; overflow-wrap:anywhere; margin:0 }
@media(max-width:992px) {
  .user-workspace { grid-template-columns:minmax(0,1fr) }
  .user-workspace .dept-tree { grid-row:2 }
  .user-workspace :deep(.admin-page > .filter-panel),
  .user-workspace :deep(.admin-page > .table-panel) { grid-column:1 }
  .tree-scroll { max-height:156px }
}
</style>
