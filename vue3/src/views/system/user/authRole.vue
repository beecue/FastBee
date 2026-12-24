<script setup lang="ts">
import { onMounted,ref } from 'vue';
import { User } from '@element-plus/icons-vue';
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
<template>
  <div class="page-grid">
    <header class="page-heading">
      <div>
        <h1>{{ s.t('admin.assignRoles') }}</h1>
        <p>{{ s.t('profileUi.roleSummary') }}</p>
      </div>
    </header>
    <section class="page-card table-panel roles">
      <div class="role-summary">
        <div class="identity">
          <User aria-hidden="true" />
          <strong>{{ text(user.userName) }}</strong>
          <span v-if="user.nickName">{{ text(user.nickName) }}</span>
        </div>
        <el-tag round effect="light">{{ s.t('profileUi.selected', { count: selected.length }) }}</el-tag>
      </div>
      <el-alert v-if="error" :title="error" type="error" />
      <el-table v-loading="loading" :data="roles.slice((page-1)*limit,page*limit)" row-key="roleId">
        <el-table-column :label="s.t('profileUi.selectRole')" width="104" align="center">
          <template #default="{ row }">
            <el-checkbox :model-value="selected.includes(row.roleId)" :aria-label="text(row.roleName) || text(row.roleId)"
                         @update:model-value="toggle(row,Boolean($event))" />
          </template>
        </el-table-column>
        <el-table-column v-for="key in ['roleId','roleName','roleKey','createTime']" :key="key" :prop="key"
                         :label="s.t('fields.'+key)" :min-width="key === 'roleId' ? 90 : key === 'createTime' ? 170 : 130" />
      </el-table>
      <Pagination :total="roles.length" v-model:page="page" v-model:limit="limit" />
      <footer class="role-actions">
        <el-button type="primary" :disabled="loading || user.userId == null" @click="save">{{ s.t('app.save') }}</el-button>
        <el-button @click="s.router.push('/system/user')">{{ s.t('app.back') }}</el-button>
      </footer>
    </section>
  </div>
</template>

<style scoped>
.role-summary, .identity, .role-actions { display:flex; flex-wrap:wrap; align-items:center; gap:10px; min-width:0 }
.role-summary { justify-content:space-between; padding:14px 16px }
.identity { color:var(--fb-muted); font-size:13px }
.identity strong { color:var(--fb-text); font-size:15px }
.identity svg {
  width:32px;
  height:32px;
  padding:7px;
  color:var(--fb-accent);
  background:var(--el-color-primary-light-9);
  border-radius:8px;
}
.role-actions { border-top:1px solid var(--fb-border); margin-top:14px; padding:12px 16px 0; justify-content:flex-end }
.role-actions .el-button + .el-button { margin-left:0 }
</style>
