<script setup lang="ts">
import EditorDrawer from '../../../components/EditorDrawer.vue';

import {ref,watch} from 'vue';import {useServices} from '../../../core/services';import {useIotPage,copy,validId} from '../../../core/iot';import {createGroupApi} from '../../../api/iot/group';import {createDeviceApi} from '../../../api/iot/device';import {entities,ids,text,type Entity} from '../../../types/admin';import Pagination from '../../../components/Pagination.vue';
const props=defineProps<{group:Entity}>(),emit=defineEmits<{close:[];saved:[]}>(),s=useServices(),api=createGroupApi(s.http),devices=createDeviceApi(s.http),page=useIotPage(s,'iot:device:list'),rows=ref<Entity[]>([]),selected=ref<Array<string|number>>([]),query=ref<Entity>({pageNum:1,pageSize:10,deviceName:''}),total=ref(0),ready=ref(false);let groupVersion=0;
async function load(){const owner=text(props.group.groupId),result=await page.read('devices',()=>devices.listDeviceByGroup({...query.value,userId:props.group.userId}));if(result&&owner===text(props.group.groupId)){rows.value=entities(result.rows);total.value=result.total??0;}}
async function initialize(){ready.value=false;selected.value=[];rows.value=[];if(!validId(props.group.groupId)){page.state.error=s.t('iot.invalidContext');return;}const owner=page.requireId(props.group.groupId),ticket=++groupVersion,reply=await page.read('ids',()=>api.getDeviceIds(owner),'iot:group:query');if(reply&&ticket===groupVersion&&owner===text(props.group.groupId)){selected.value=ids(reply.data);ready.value=true;await load();}}
function select(row:Entity,on:boolean){if(!ready.value)return;const id=text(row.deviceId);selected.value=selected.value.filter(value=>text(value)!==id);if(on)selected.value.push(id);}
async function save(){const owner=copy(props.group),ticket=groupVersion;if(!ready.value)return;const payload={...owner,deviceIds:[...selected.value]};if(await page.write('iot:group:edit',()=>api.updateDeviceGroups(payload),false,()=>ticket===groupVersion&&page.allowed('iot:group:add')&&text(owner.groupId)===text(props.group.groupId))){emit('saved');emit('close');}}
watch(()=>props.group,()=>{query.value={pageNum:1,pageSize:10,deviceName:''};void initialize();},{deep:true});page.onStart(()=>void initialize());defineExpose({rows,selected,query,select,save,initialize,load,ready});
</script><template>
  <EditorDrawer :model-value="true" :size="720" :busy="page.state.saving" :title="s.t('iot.bindDevices')" @close="emit('close')">
    <el-alert v-if="page.state.error" :title="page.state.error" type="error" />
    <div class="editor-section-bar">
      <el-input :model-value="text(query.deviceName)" :placeholder="s.t('iot.field.deviceName')" clearable
        :aria-label="s.t('iot.field.deviceName')" @update:model-value="query.deviceName=$event" @keyup.enter="query.pageNum=1;load()" />
      <el-button type="primary" plain @click="query.pageNum=1;load()">{{ s.t('admin.search') }}</el-button>
      <el-button @click="rows.forEach(row=>select(row,true))">{{ s.t('admin.selectAll') }}</el-button>
    </div>
    <el-table :data="rows">
      <el-table-column width="48">
        <template #default="{row}">
          <el-checkbox :aria-label="text(row.deviceName)" :model-value="selected.map(text).includes(text(row.deviceId))"
            @change="(value:unknown)=>select(row,value===true)" />
        </template>
      </el-table-column>
      <el-table-column prop="deviceName" :label="s.t('iot.field.deviceName')" />
      <el-table-column prop="serialNumber" :label="s.t('iot.field.serialNumber')" />
    </el-table>
    <Pagination :total="total" :page="Number(query.pageNum)" :limit="Number(query.pageSize)"
      @update:page="query.pageNum=$event" @update:limit="query.pageSize=$event" @pagination="load" />
    <template #footer>
      <el-button :disabled="page.state.saving" @click="emit('close')">{{ s.t('app.cancel') }}</el-button>
      <el-button type="primary" :disabled="!ready" :loading="page.state.saving" @click="save">{{ s.t('app.save') }}</el-button>
    </template>
  </EditorDrawer>
</template>
