<script setup lang="ts">
import { reactive,watch,ref } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList,treeRows,treeChoices } from '../../../core/admin';
import { createSystemMenuApi } from '../../../api/admin/system/menu';
import { entity,entities,identifier,type AdminReply,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import IconsDialog from '../../tool/build/IconsDialog.vue';
import AdminGrid from '../../../components/AdminGrid.vue';
import AppIcon from '../../../components/AppIcon.vue';
const s=useServices(),api=createSystemMenuApi(s.http),iconOpen=ref(false);
// 保存成功后重新读取本人有权访问的路由，不把菜单管理列表直接作为导航。
function syncNavigation<T>(write: (value: T) => Promise<AdminReply>) {
  return async (value: T) => {
    const epoch = s.user.epoch;
    const result = await write(value);
    if (epoch === s.user.epoch) void s.refreshMenus();
    return result;
  };
}
const model=createAdminList(s,{"title":"admin.menu","pk":"menuId","permission":"system:menu","filters":[{"key":"menuName","label":"fields.menuName"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"}],"fields":[{"key":"parentId","label":"fields.parentId","kind":"tree"},{"key":"menuType","label":"fields.menuType","kind":"select","choices":[{"value":"M","label":"","labelKey":"admin.directory"},{"value":"C","label":"","labelKey":"admin.menuEntry"},{"value":"F","label":"","labelKey":"admin.menuButton"}]},{"key":"icon","label":"fields.icon"},{"key":"menuName","label":"fields.menuName","required":true,"max":50},{"key":"orderNum","label":"fields.orderNum","kind":"number"},{"key":"isFrame","label":"fields.isFrame","kind":"select","choices":[{"value":"0","label":"","labelKey":"admin.yes"},{"value":"1","label":"","labelKey":"admin.no"}]},{"key":"path","label":"fields.path","required":true},{"key":"component","label":"fields.component"},{"key":"perms","label":"fields.perms","max":100},{"key":"query","label":"fields.query"},{"key":"isCache","label":"fields.isCache","kind":"select","choices":[{"value":"0","label":"","labelKey":"admin.cacheEnabled"},{"value":"1","label":"","labelKey":"admin.cacheDisabled"}]},{"key":"visible","label":"fields.visible","kind":"select","choices":[{"value":"0","label":"","labelKey":"admin.visible"},{"value":"1","label":"","labelKey":"admin.hidden"}]},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"}],"defaults":{"parentId":0,"menuType":"M","orderNum":0,"isFrame":"1","isCache":"0","visible":"0","status":"0","icon":"#"},"columns":[{"key":"menuName","label":"fields.menuName"},{"key":"icon","label":"fields.icon"},{"key":"orderNum","label":"fields.orderNum"},{"key":"perms","label":"fields.perms"},{"key":"component","label":"fields.component"},{"key":"status","label":"fields.status","dict":"sys_normal_disable"},{"key":"createTime","label":"fields.createTime"}],"dates":false,"paged":false,"treeParent":"parentId", list:api.listMenu,fetch:id=>api.getMenu(id),add:syncNavigation(api.addMenu),update:syncNavigation(api.updateMenu),remove:syncNavigation(api.delMenu)});

for(const field of model.definition.fields??[]){if(['icon','isFrame','path','component','query','isCache','visible'].includes(field.key))field.hidden=form=>form.menuType==='F'||(['component','query','isCache'].includes(field.key)&&form.menuType!=='C');}
const options=reactive<Record<string,Entity[]>>({parentId:[]});
watch(()=>[model.state.open,model.state.form,s.user.epoch,s.user.permissions.join('|')],async(_,__,onCleanup)=>{options.parentId=[];if(!model.state.open||!model.permitted('list'))return;let stale=false;onCleanup(()=>{stale=true;});try{const result=await api.listMenu({});if(stale)return;const rows=treeRows(entities(result.data??result.rows),'menuId');options.parentId=[{id:0,label:s.t('admin.root'),children:treeChoices(rows,'menuId','menuName')}];}catch(error){if(!stale)model.state.formError=errorText(error);}});
watch(()=>[model.state.open,model.state.form,model.state.form.menuType,s.user.epoch,s.user.permissions.join('|')],()=>{iconOpen.value=false;},{flush:'sync'});
function selectIcon(value:string){if(model.state.open&&model.state.form.menuType!=='F'&&model.permitted(model.state.editing?'edit':'add'))model.state.form.icon=value;}
async function addChild(row:Entity){await model.edit();model.state.form.parentId=row.menuId;}
</script>
<template>
  <AdminGrid :model="model" :options="options">
    <template #after-icon="{ form }">
      <AppIcon v-if="form.icon && form.icon !== '#'" :name="String(form.icon)" />
      <el-button class="editor-field-action" plain type="primary"
        :disabled="!model.permitted(model.state.editing ? 'edit' : 'add')" @click="iconOpen=true">
        {{ s.t('fields.icon') }}
      </el-button>
      <IconsDialog v-model="iconOpen" :active-icon="String(form.icon ?? '')" @select="selectIcon" />
    </template>
    <template #actions="{ row }">
      <el-button v-if="model.permitted('add')" link type="primary" @click="addChild(row)">{{ s.t('admin.addChild') }}</el-button>
    </template>
  </AdminGrid>
</template>
