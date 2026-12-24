<script setup lang="ts">
import EditorDrawer from '../../../components/EditorDrawer.vue';
import {ref,watch} from 'vue';import {useServices} from '../../../core/services';import {useIotPage,copy,validId,quietHttp} from '../../../core/iot';import {createAuthorizeApi} from '../../../api/iot/authorize';import {createDeviceApi} from '../../../api/iot/device';import {entities,entity,text,type Entity} from '../../../types/admin';import Pagination from '../../../components/Pagination.vue';import IotPicker from '../../../components/IotPicker.vue';
const props=defineProps<{product:Entity}>(),s=useServices(),api=createAuthorizeApi(quietHttp(s.http)),devices=createDeviceApi(quietHttp(s.http)),page=useIotPage(s,'iot:authorize:list'),query=ref<Entity>({pageNum:1,pageSize:10,serialNumber:'',authorizeCode:'',status:null}),rows=ref<Entity[]>([]),total=ref(0),selected=ref<Entity[]>([]),form=ref<Entity>(),editorOpen=ref(false),picking=ref(false),creating=ref(false),createNum=ref(10),binding=ref(false),deviceDetail=ref<Entity>();let version=0;
async function load(){if(!validId(props.product.productId))return;const result=await page.read('list',()=>api.listAuthorize({...query.value,productId:props.product.productId}));if(result){rows.value=entities(result.rows);total.value=result.total??0;selected.value=[];}}
function closeEditor(){version++;page.invalidate();page.state.error='';form.value=undefined;editorOpen.value=false;picking.value=false;creating.value=false;}
function openCreate(){closeEditor();creating.value=true;}
async function edit(row:Entity,bind=false){closeEditor();binding.value=bind;const ticket=version;editorOpen.value=true;const result=await page.read('detail',()=>api.getAuthorize(text(row.authorizeId)),'iot:authorize:query');if(result&&ticket===version){form.value=entity(result.data);picking.value=bind;}}
function choose(values:Entity[]){const device=values[0];if(form.value&&device){Object.assign(form.value,{deviceId:device.deviceId,serialNumber:device.serialNumber,userId:device.userId,userName:device.userName});picking.value=false;}}
async function save(){if(!form.value)return;const currentForm=form.value,value=copy(currentForm),owner=text(props.product.productId),ticket=version;if(binding.value&&!validId(value.deviceId))return s.ui.error(s.t('iot.selectDevice'));if(await page.write('iot:authorize:edit',()=>api.updateAuthorize(value),false,()=>ticket===version&&form.value===currentForm&&owner===text(props.product.productId))){closeEditor();await load();}}
async function create(){const owner=text(props.product.productId),ticket=version,count=createNum.value;if(!validId(owner)||!Number.isInteger(count)||count<1)return s.ui.error(s.t('iot.invalidCount'));if(await page.write('iot:authorize:add',()=>api.addProductAuthorizeByNum({productId:props.product.productId,createNum:count}),false,()=>ticket===version&&creating.value&&owner===text(props.product.productId))){closeEditor();await load();}}
async function remove(row?:Entity){const values=row?[row]:selected.value;if(!values.length||values.some(value=>validId(value.deviceId)))return;const ids=values.map(value=>text(value.authorizeId)).join(','),ticket=version;if(await page.write('iot:authorize:remove',()=>api.delAuthorize(ids),true,()=>ticket===version))await load();}
async function exportData(){await page.write('iot:authorize:export',()=>s.http.download('/iot/authorize/export',{...query.value,productId:props.product.productId},'authorize.xlsx'));}
async function view(row:Entity){const result=await page.read('device',()=>devices.getDeviceBySerialNumber(text(row.serialNumber)),'iot:device:query');if(result)deviceDetail.value=entity(result.data);}
function reset(){query.value={pageNum:1,pageSize:10,serialNumber:'',authorizeCode:'',status:null};void load();}
watch(()=>props.product.productId,()=>{closeEditor();deviceDetail.value=undefined;reset();});page.onStart(()=>{closeEditor();void load();});watch(()=>page.allowed(),allowed=>{if(!allowed)closeEditor();});defineExpose({query,rows,selected,form,picking,creating,createNum,editorOpen,closeEditor,openCreate,load,create,edit,save,remove,choose,view,exportData});
</script><template><section class="page-grid"><el-alert v-if="page.state.error && !editorOpen && !creating" :title="page.state.error" type="error"/><div class="iot-inline"><el-input :model-value="text(query.serialNumber)" @update:model-value="query.serialNumber=$event" :placeholder="s.t('iot.field.serialNumber')"/><el-input :model-value="text(query.authorizeCode)" @update:model-value="query.authorizeCode=$event" :placeholder="s.t('iot.field.authorizeCode')"/><el-select v-model="query.status"><el-option v-for="value in [1,2]" :key="value" :value="value" :label="s.t('iot.authorizeStatus.'+value)"/></el-select><el-button @click="query.pageNum=1;load()">{{s.t('admin.search')}}</el-button><el-button @click="reset">{{s.t('admin.reset')}}</el-button></div><div class="iot-inline"><el-button v-if="page.allowed('iot:authorize:add')" @click="openCreate">{{s.t('admin.add')}}</el-button><el-button v-if="page.allowed('iot:authorize:remove')" :disabled="!selected.length" @click="remove()">{{s.t('admin.remove')}}</el-button><el-button v-if="page.allowed('iot:authorize:export')" @click="exportData">{{s.t('admin.export')}}</el-button></div><el-table :data="rows" @selection-change="selected=$event"><el-table-column type="selection" :selectable="(row:Entity)=>!validId(row.deviceId)"/><el-table-column v-for="key in ['authorizeCode','serialNumber','status','userName','createTime','remark']" :key="key" :prop="key" :label="s.t('iot.field.'+key)"/><el-table-column :label="s.t('app.actions')"><template #default="{row}"><el-button v-if="page.allowed('iot:authorize:edit')&&Number(row.status)===1&&!validId(row.deviceId)" @click="edit(row,true)">{{s.t('iot.authorize')}}</el-button><el-button v-if="page.allowed('iot:authorize:edit')" @click="edit(row)">{{s.t('admin.edit')}}</el-button><el-button v-if="!validId(row.deviceId)&&page.allowed('iot:authorize:remove')" @click="remove(row)">{{s.t('admin.remove')}}</el-button><el-button v-if="row.serialNumber" @click="view(row)">{{s.t('iot.devices')}}</el-button></template></el-table-column></el-table><Pagination :total="total" :page="Number(query.pageNum)" :limit="Number(query.pageSize)" @update:page="query.pageNum=$event" @update:limit="query.pageSize=$event" @pagination="load"/>
<el-dialog class="editor-prompt" append-to-body width="440px" :model-value="creating"
  :title="s.t('editorUi.createCodes')" :show-close="!page.state.saving"
  :close-on-click-modal="!page.state.saving" :close-on-press-escape="!page.state.saving"
  @update:model-value="(value:boolean)=>{if(!value)closeEditor();}">
  <el-alert v-if="page.state.error" :title="page.state.error" type="error" :closable="false" />
  <el-form label-position="top" class="console-editor-form" @submit.prevent>
    <el-form-item :label="s.t('editorUi.count')" required>
      <el-input-number v-model="createNum" :disabled="page.state.saving" :min="1" />
    </el-form-item>
  </el-form>
  <template #footer>
    <el-button :disabled="page.state.saving" @click="closeEditor">{{ s.t('app.cancel') }}</el-button>
    <el-button type="primary" :loading="page.state.saving" @click="create">{{ s.t('app.confirm') }}</el-button>
  </template>
</el-dialog>
<EditorDrawer :size="520" :busy="page.state.saving" :model-value="editorOpen"
  :title="s.t(binding ? 'iot.authorize' : 'editorUi.editCode')" @update:model-value="(value:boolean)=>{if(!value)closeEditor();}">
  <el-alert v-if="page.state.error" :title="page.state.error" type="error" :closable="false" />
  <template v-if="form">
    <p class="editor-notice">{{ text(form.authorizeCode) }}</p>
    <el-form label-position="top" @submit.prevent>
      <el-form-item v-if="binding" :label="s.t('editorUi.device')">
        <el-button @click="picking=true">{{ text(form.serialNumber) || s.t('iot.selectDevice') }}</el-button>
      </el-form-item>
      <el-form-item :label="s.t('fields.remark')">
        <el-input type="textarea" :rows="3" :model-value="text(form.remark)" @update:model-value="form!.remark=$event" :aria-label="s.t('fields.remark')" />
      </el-form-item>
    </el-form>
  </template>
  <template #footer>
    <el-button :disabled="page.state.saving" @click="closeEditor">{{ s.t('app.cancel') }}</el-button>
    <el-button type="primary" :loading="page.state.saving" :disabled="!form" @click="save">{{ s.t('app.save') }}</el-button>
  </template>
</EditorDrawer>
<IotPicker v-if="picking" title="iot.selectDevice" pk="deviceId" name-key="deviceName" :list="devices.listUnAuthDevice" :query="{productId:product.productId}" permission="iot:device:list" @select="choose" @cancel="picking=false"/>
<el-dialog :model-value="!!deviceDetail" :title="s.t('iot.devices')" @close="deviceDetail=undefined"><p>{{deviceDetail?.deviceName}} · {{deviceDetail?.serialNumber}}</p><el-button v-if="deviceDetail" @click="s.router.push({path:'/iot/device-edit',query:{deviceId:text(deviceDetail.deviceId)}})">{{s.t('admin.details')}}</el-button></el-dialog></section></template>
