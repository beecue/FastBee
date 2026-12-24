<script setup lang="ts">
import EditorDrawer from '../../../components/EditorDrawer.vue';
import { isDeviceOwner, isSharedDevice, positiveId } from '../../../core/device-access';
import {inject,ref,watch} from 'vue';import {useServices} from '../../../core/services';import {useIotPage,copy,quietHttp} from '../../../core/iot';import {DEVICE_CONTEXT} from '../../../core/iot-mqtt';import {createDeviceuserApi} from '../../../api/iot/deviceuser';import {createModelApi} from '../../../api/iot/model';import {entities,entity,text,type Entity} from '../../../types/admin';import Pagination from '../../../components/Pagination.vue';
const s=useServices(),context=inject(DEVICE_CONTEXT);if(!context)throw Error(s.t('iot.invalidContext'));const api=createDeviceuserApi(quietHttp(s.http)),models=createModelApi(quietHttp(s.http)),page=useIotPage(s,'iot:device:list'),rows=ref<Entity[]>([]),total=ref(0),query=ref<Entity>({pageNum:1,pageSize:10}),phone=ref(''),form=ref<Entity>(),editorOpen=ref(false),rights=ref<Entity[]>([]),selected=ref<string[]>([]),editing=ref(false);let version=0;
const canShare = () => isDeviceOwner(context!.device) && page.allowed() && page.allowed('iot:device:share');
const canEdit = () => canShare() && page.allowed('iot:device:edit') && page.allowed('iot:device:query');
const canRemove = () => canShare() && page.allowed('iot:device:remove');
let memberId: string | undefined;

function matchesDevice(row: Entity) {
  return positiveId(row.deviceId) === text(context!.device.deviceId);
}

function editableMember(row: Entity) {
  if (!positiveId(row.userId)) return false;
  // 旧成员摘要只返回用户和已分配权限。完整关系还须校验所属设备与成员类型。
  if (!('deviceId' in row) && !('isOwner' in row)) return typeof row.perms === 'string';
  return matchesDevice(row) && isSharedDevice(row);
}

async function load(){
  const result = await page.read('users', () => api.listDeviceUser({...query.value, deviceId:context!.device.deviceId}));
  if (result) {rows.value = entities(result.rows); total.value = result.total ?? 0;}
}

function closeEditor(){
  version++;
  page.invalidate();
  page.state.error = '';
  memberId = undefined;
  form.value = undefined;
  editorOpen.value = false;
  rights.value = [];
  selected.value = [];
}

function beginEditor(){
  closeEditor();
  editorOpen.value = true;
  return version;
}

async function permissions(value: Entity, ticket: number){
  const result = await page.read('permissions', () => models.permListModel(text(context!.device.productId)));
  if (!result || ticket !== version || !canShare()) return;
  rights.value = [
    {identifier:'timer', modelName:s.t('iot.timer')}, {identifier:'log', modelName:s.t('iot.logs')},
    {identifier:'monitor', modelName:s.t('iot.monitor')}, {identifier:'statistic', modelName:s.t('iot.statistics')},
    ...entities(result.data)
  ];
  selected.value = text(value.perms).split(',').filter(Boolean);
  memberId = positiveId(value.userId);
  form.value = copy(value);
}

async function lookup(){
  if (!canShare() || !phone.value.trim()) return;
  const ticket = beginEditor(), number = phone.value;
  const result = await page.read('lookup', () => api.shareUser({phonenumber:number, deviceId:context!.device.deviceId}), 'iot:device:share');
  if (!result || ticket !== version || !canShare()) return;
  const user = entity(result.data);
  if (!positiveId(user.userId)) return s.ui.warning(s.t('iot.userNotFound'));
  editing.value = false;
  await permissions(user, ticket);
}

async function edit(row: Entity){
  if (!canEdit() || !editableMember(row)) return;
  const ticket = beginEditor(), userId = text(row.userId);
  const result = await page.read('user', () => api.getDeviceUser(text(context!.device.deviceId), userId), 'iot:device:query');
  if (!result || ticket !== version || !canEdit()) return;
  const member = entity(result.data);
  if (!editableMember(member) || positiveId(member.userId) !== userId || ('deviceId' in row && !matchesDevice(member))) {
    closeEditor();
    page.state.error = s.t('iot.invalidContext');
    return;
  }
  editing.value = true;
  await permissions(member, ticket);
}

async function save(){
  if (!form.value || !memberId || !canShare() || positiveId(form.value.userId) !== memberId) return;
  const currentForm = form.value, isEditing = editing.value, device = copy(context!.device), ticket = version;
  if (isEditing && (!canEdit() || !editableMember(currentForm))) return;
  const allowed = new Set(rights.value.map(row => text(row.identifier)));
  if (selected.value.some(id => !allowed.has(id))) return;
  const data = {...copy(currentForm), deviceId:device.deviceId, deviceName:device.deviceName, perms:[...selected.value].join(',')};
  const saved = await page.write(isEditing ? 'iot:device:edit' : 'iot:device:share',
    () => isEditing ? api.updateDeviceUser(data) : api.addDeviceUser(data), false,
    () => ticket === version && form.value === currentForm && matchesDevice(data) && (isEditing ? canEdit() : canShare()));
  if (saved) {closeEditor(); phone.value = ''; await load();}
}

async function remove(row: Entity){
  if (!canRemove() || !matchesDevice(row) || !isSharedDevice(row) || !positiveId(row.userId)) return;
  const data = copy(row), ticket = version;
  if (await page.write('iot:device:remove', () => api.delDeviceUser(data), true,
    () => ticket === version && matchesDevice(data) && canRemove())) await load();
}
watch(()=>context!.device.deviceId,()=>{closeEditor();rows.value=[];void load();});page.onStart(()=>{closeEditor();void load();});watch(()=>page.allowed(),allowed=>{if(!allowed)closeEditor();});defineExpose({rows,query,form,rights,selected,phone,editorOpen,closeEditor,load,lookup,edit,save,remove});
</script><template><section class="page-grid"><el-alert v-if="page.state.error" :title="page.state.error" type="error"/><div v-if="canShare()" class="iot-inline"><el-input v-model="phone" :aria-label="s.t('iot.field.phonenumber')"/><el-button @click="lookup">{{s.t('iot.share')}}</el-button></div><el-table :data="rows"><el-table-column v-for="key in ['userName','phonenumber','isOwner','perms','remark']" :key="key" :prop="key" :label="s.t('iot.field.'+key)"/><el-table-column :label="s.t('app.actions')"><template #default="{row}"><template v-if="matchesDevice(row)&&isSharedDevice(row)&&positiveId(row.userId)"><el-button v-if="canEdit()" @click="edit(row)">{{s.t('admin.edit')}}</el-button><el-button v-if="canRemove()" @click="remove(row)">{{s.t('admin.remove')}}</el-button></template></template></el-table-column></el-table><Pagination :total="total" :page="Number(query.pageNum)" :limit="Number(query.pageSize)" @update:page="query.pageNum=$event" @update:limit="query.pageSize=$event" @pagination="load"/><EditorDrawer :size="560" :busy="page.state.saving" :model-value="editorOpen" :title="s.t('iot.share')" @update:model-value="(value:boolean)=>{if(!value)closeEditor();}"><template v-if="form"><p class="editor-notice">{{form.userName}} · {{form.phonenumber}}</p><el-form label-position="top"><el-form-item :label="s.t('editorUi.rights')"><el-checkbox-group v-model="selected"><el-checkbox v-for="right in rights" :key="text(right.identifier)" :value="text(right.identifier)">{{right.modelName}}</el-checkbox></el-checkbox-group></el-form-item><el-form-item :label="s.t('fields.remark')"><el-input type="textarea" :rows="3"  :model-value="text(form.remark)" @update:model-value="form!.remark=$event" :aria-label="s.t('fields.remark')"/></el-form-item></el-form></template><template #footer><el-button :disabled="page.state.saving" @click="closeEditor">{{s.t('app.cancel')}}</el-button><el-button type="primary" :loading="page.state.saving" :disabled="!form" @click="save">{{s.t('app.save')}}</el-button></template></EditorDrawer></section></template>
