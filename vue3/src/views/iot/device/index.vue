<script setup lang="ts">
import { Monitor, MoreFilled, Plus, View } from '@element-plus/icons-vue';
import IotCatalog from '../IotCatalog.vue';
import {ref,watch} from 'vue';import {useRoute} from 'vue-router';import {useServices} from '../../../core/services';import {createAdminList} from '../../../core/admin';import {useIotPage,copy} from '../../../core/iot';import {useIotMqtt} from '../../../core/iot-mqtt';import {createDeviceApi} from '../../../api/iot/device';import {createSipdeviceApi} from '../../../api/iot/sipdevice';import {createGroupApi} from '../../../api/iot/group';import {entity,entities,text,type Entity} from '../../../types/admin';import AdminGrid from '../../../components/AdminGrid.vue';import DeviceQr from '../../../components/DeviceQr.vue';
import { deviceListVersion } from './list-version';

const s=useServices(),route=useRoute(),api=createDeviceApi(s.http),page=useIotPage(s,'iot:device:list'),groups=ref<Record<string,Entity[]>>({groupId:[]}),view=ref('table'),summary=ref<Entity>(),qr=ref('');
const mqtt=useIotMqtt(s,'iot:device:list',(topic,data)=>{const parts=topic.split('/'),row=model.state.rows.find(value=>text(value.serialNumber)===parts[2]&&text(value.productId)===parts[1]);if(row&&parts[3]==='status'){const payload=entity(data);for(const key of ['status','isShadow','rssi'])if(payload[key]!==undefined)row[key]=payload[key];}});
const initial=()=>({productId:route.query.productId,serialNumber:route.query.sn,groupId:route.query.groupId,pageNum:Number(route.query.pageNum)||1});
const currentVersion = () => s.preferences.language + ':' + deviceListVersion(s);
let requestedVersion: string;
let resultVersion: string | undefined;
const model = createAdminList(s, {
  title: 'iot.title.device', pk: 'deviceId', permission: 'iot:device', selection: false, query: initial(),
  filters: [
    { key: 'deviceName', label: 'iot.field.deviceName' },
    { key: 'serialNumber', label: 'iot.field.serialNumber' },
    { key: 'status', label: 'fields.status', kind: 'select', dict: 'iot_device_status', valueType: 'number' },
    { key: 'groupId', label: 'iot.field.groupName', kind: 'select' },
  ],
  columns: ['deviceName', 'serialNumber', 'productName', 'status', 'isShadow', 'networkAddress', 'firmwareVersion', 'activeTime']
    .map(key => ({ key, label: 'iot.field.' + key, ...(key === 'status' ? { dict: 'iot_device_status' } : key === 'isShadow' ? { dict: 'iot_yes_no' } : {}) })),
  async list(query) {
    mqtt.stop();
    resultVersion = undefined;
    requestedVersion = currentVersion();
    const result = await api.listDeviceShort({ ...query, params: { ...entity(query.params) } });
    const items = entities(result.rows);
    const rows = items.filter(row => Number(row.deviceId) !== 118);
    // 只有当前页包含全部结果时才能按可见行数计数。跨页时保留服务端总数，避免隐藏末页入口。
    const total = Number(result.total ?? items.length);
    return { ...result, rows, total: total === items.length ? rows.length : total };
  },
});

// 只有 AdminList 通过请求代次和会话检查后才会写入 rows。空结果也可复用，中断和失败不能复用。
watch(() => model.state.rows, rows => {
  if (!model.state.loading || model.state.error) return;
  resultVersion = requestedVersion;
  if (page.state.active && rows.length) void mqtt.start(rows, 'list');
}, { flush: 'sync' });

const listPath = route.path;
const routeFilters = () => [route.query.t, route.query.productId, route.query.groupId, route.query.sn];
let appliedFilters = routeFilters();

// 表格和卡片共用同一份行数据，等待新结果时不能继续操作旧设备。
function clearDeviceRows() {
  model.state.rows = [];
  summary.value = undefined;
  qr.value = '';
}

function applyRouteFilters() {
  const filters = routeFilters();
  if (filters.every((value, i) => value === appliedFilters[i])) return false;
  appliedFilters = filters;
  clearDeviceRows();
  model.definition.query = initial();
  model.reset();
  return true;
}
watch(() => route.fullPath, () => {
  if (route.path === listPath && page.state.active) applyRouteFilters();
});

function restoreList() {
  if (route.path !== listPath || !page.state.active || !page.allowed() || applyRouteFilters()) return;
  const latest = currentVersion();
  if (resultVersion !== latest) {
    // 激活和保存通知可能相邻到达。只复用同版本的在途读取，旧读取由 AdminList 丢弃。
    if (model.state.loading && requestedVersion === latest) return;
    clearDeviceRows();
    void model.load();
  } else if (model.state.rows.length) {
    void mqtt.start(model.state.rows, 'list');
  }
}

watch(() => deviceListVersion(s), restoreList);
page.onStart(() => {
  void page.read('groups', () => createGroupApi(s.http).listGroup({ pageNum: 1, pageSize: 100 }), 'iot:group:list').then(reply => {
    if (reply) groups.value.groupId = entities(reply.rows).map(row => ({ ...row, id: row.groupId, label: row.groupName }));
  });
  restoreList();
});
function edit(row?:Entity,activeName='basic'){if(!page.allowed(row?'iot:device:query':'iot:device:add'))return;void s.router.push({path:'/iot/device-edit',query:{deviceId:text(row?.deviceId??0),isSubDev:Number(row?.subDeviceCount??0)>0?1:0,pageNum:model.state.query.pageNum,activeName}});}
async function remove(row:Entity){const current=copy(row);if(await page.write('iot:device:remove',async()=>{if(Number(current.deviceType)===3)await createSipdeviceApi(s.http).delSipDeviceBySipId(text(current.serialNumber));await api.delDevice(text(current.deviceId));},true))await model.load();}
function showQr(row:Entity){qr.value=JSON.stringify({type:1,deviceNumber:row.serialNumber,productId:row.productId,productName:row.productName});}
defineExpose({model,mqtt,groups,view,edit,remove,summary,qr,showQr});
</script>

<template>
  <AdminGrid :model="model" :options="groups" manual-load :defer-language-reload="!page.state.active">
    <template #catalog>
      <IotCatalog v-model:view="view" :model="model" :groups="groups.groupId">
        <template #toolbar>
          <el-button v-if="page.allowed('iot:device:add')" :icon="Plus" @click="edit()">{{ s.t('admin.add') }}</el-button>
        </template>
        <template #actions="{ row }">
          <el-button link type="primary" :icon="View" @click="edit(row)">{{ s.t('admin.details') }}</el-button>
          <el-button link :icon="Monitor" :disabled="Number(row.deviceType) === 3"
            :title="Number(row.deviceType) === 3 ? s.t('sipUi.playerDeferred') : undefined"
            @click="edit(row, 'runningStatus')">{{ s.t('iot.running') }}</el-button>
          <el-dropdown trigger="click" placement="bottom-end">
            <el-button link :icon="MoreFilled" :aria-label="s.t('catalogUi.more')" />
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="summary = row">{{ s.t('iot.summary') }}</el-dropdown-item>
                <el-dropdown-item @click="showQr(row)">{{ s.t('iot.qr') }}</el-dropdown-item>
                <el-dropdown-item v-if="page.allowed('iot:device:remove')" divided
                  @click="remove(row)">{{ s.t('admin.remove') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>
      </IotCatalog>
    </template>
    <el-dialog :model-value="!!summary" :title="s.t('iot.summary')" @close="summary = undefined">
      <el-descriptions v-if="summary" :column="1">
        <el-descriptions-item v-for="key in ['deviceName', 'serialNumber', 'productName', 'firmwareVersion', 'networkAddress', 'networkIp', 'activeTime']"
          :key="key" :label="s.t('iot.field.' + key)">{{ summary[key] }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
    <el-dialog :model-value="!!qr" :title="s.t('iot.qr')" @close="qr = ''">
      <DeviceQr v-if="qr" :value="qr" />
    </el-dialog>
  </AdminGrid>
</template>
