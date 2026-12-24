<script setup lang="ts">
import { ArrowLeft, Connection, Document, Location, Monitor as MonitorIcon } from '@element-plus/icons-vue';
import EditorSection from '../../../components/EditorSection.vue';
import { resolveDeviceAccess } from '../../../core/device-access';
import {useEditTarget} from '../edit-target';
import {ref,reactive,computed,provide,watch} from 'vue';import {useRoute} from 'vue-router';import type {DeviceSummary} from '../../../types';import {useServices} from '../../../core/services';import {useIotPage,validId,copy,quietHttp} from '../../../core/iot';import {useIotMqtt,DEVICE_CONTEXT,sharedPermission,type DeviceContext} from '../../../core/iot-mqtt';import {createDeviceApi} from '../../../api/iot/device';import {createModelApi} from '../../../api/iot/model';import {createDeviceuserApi} from '../../../api/iot/deviceuser';import {entity,entities,text,type Entity,type Field,type Dictionary} from '../../../types/admin';import AdminFields from '../../../components/AdminFields.vue';import DeviceMap from '../../../components/DeviceMap.vue';import CodeEditor from '../../../components/CodeEditor.vue';import {copyBrowserText} from '../../../core/iot-sdk';import DeviceQr from '../../../components/DeviceQr.vue';import Products from './product-list.vue';import Running from './running-status.vue';import Monitor from './device-monitor.vue';import Timer from './device-timer.vue';import Logs from './device-log.vue';import Functions from './device-functionlog.vue';import Users from './device-user.vue';import SipIdGen from '../sip/sipidGen.vue';import {createSipConfigApi} from '../../../api/iot/sipConfig';
import { markDeviceListChanged } from './list-version';

const s=useServices(),route=useRoute(),api=createDeviceApi(s.http),page=useIotPage(s,''),form=ref<Entity>({}),active=ref('basic'),picking=ref(false),qr=ref(''),summaryOpen=ref(false),connection=ref<Entity>(),dicts=reactive<Dictionary>({});let version=0,connectionVersion=0;const sipIdGen=ref<InstanceType<typeof SipIdGen>>(),isSip=computed(()=>Number(form.value.deviceType)===3||text(form.value.transport).toUpperCase()==='GB28181');
const packet=reactive({topic:'',data:undefined as unknown,revision:0}),mqtt=useIotMqtt(s,'iot:device:query',(topic,data)=>{packet.topic=topic;packet.data=data;packet.revision++;if(topic.endsWith('/status/post')){const value=entity(data);for(const key of ['status','isShadow','rssi'])if(value[key]!==undefined)form.value[key]=value[key];}}),context=reactive<DeviceContext>({device:form.value,model:{},packet,mqtt});provide(DEVICE_CONTEXT,context);watch(form,value=>{context.device=value;},{flush:'sync'});
const edit = useEditTarget(s, page, 'device', () => route.query.deviceId, form);
const { editing, loadError, retryable } = edit;
const relations = createDeviceuserApi(s.http);
const viewer = ref(s.user.user?.userId);
const sameUser = computed(() => viewer.value != null && viewer.value === s.user.user?.userId);
const ready = computed(() => sameUser.value && edit.ready.value);
const canSave = computed(() => sameUser.value && edit.canSave.value);
let sourceOwner: unknown;
let sourceStatus: unknown;
// 仅记录本次表单实际接收的预留号。手改、重读和保存成功后不再自动撤去该输入。
let generatedSip: { serial: string; previous: string } | undefined;
watch(() => [form.value, form.value.serialNumber], () => { generatedSip = undefined; }, { flush: 'sync' });
const tabs=computed(()=>[{name:'deviceMonitor',right:'monitor',label:'iot.monitor'},{name:'deviceTimer',right:'timer',label:'iot.timer'},{name:'deviceLog',right:'log',label:'iot.logs'},{name:'deviceFunction',right:'log',label:'iot.functionLogs'},{name:'deviceUser',right:'share',label:'iot.users'}].filter(tab=>ready.value&&validId(form.value.deviceId)&&page.allowed('iot:device:query')&&(tab.name==='deviceUser'||(Number(form.value.deviceType)!==3&&sharedPermission(s,form.value,tab.right)))));
const defaults=()=>({deviceId:0,deviceName:'',productId:null,productName:'',serialNumber:'',firmwareVersion:1,status:1,isShadow:0,locationWay:1,clientId:0,remark:''});
const fields=computed<Field[]>(()=>[{key:'deviceName',label:'iot.field.deviceName',required:true},{key:'productName',label:'iot.field.productName',readonly:true},{key:'serialNumber',label:'iot.field.serialNumber',required:true,readonly:Number(form.value.status)!==1,max:32},{key:'firmwareVersion',label:'iot.field.firmwareVersion',kind:'number',readonly:Number(form.value.status)!==1},{key:'isShadow',label:'iot.field.isShadow',kind:'select',valueType:'number',choices:[{value:0,label:'',labelKey:'iot.no'},{value:1,label:'',labelKey:'iot.yes'}]},{key:'remark',label:'fields.remark',kind:'textarea'},{key:'locationWay',label:'iot.field.locationWay',kind:'select',dict:'iot_location_way',valueType:'number'},...['longitude','latitude','networkAddress'].map(key=>({key,label:'iot.field.'+key,readonly:Number(form.value.locationWay)!==3})),...['networkIp','activeTime','rssi'].map(key=>({key,label:'iot.field.'+key,readonly:true}))]);
const currentLoad = (ticket: number) => ticket === version && sameUser.value && page.state.active && page.allowed('iot:device:query');

async function prepare(data: Entity, ticket: number): Promise<boolean> {
  if (!currentLoad(ticket) || !edit.matches(data) || !validId(data.productId)) return false;
  const user = s.user.user;
  if (!user) return false;
  const current = copy(data);
  const access = await resolveDeviceAccess(current, user, () => page.read('rights',
    () => relations.getDeviceUser(text(current.deviceId), user.userId), 'iot:device:query'));
  if (!currentLoad(ticket) || !access) return false;
  // 表单和子页只使用当前用户的关系。写回与保存后重读仍以接口原始标记为准。
  sourceOwner = data.isOwner;
  sourceStatus = data.status;
  current.isOwner = access.kind === 'owner' ? 1 : access.kind === 'shared' ? 0 : null;
  current.userPerms = access.kind === 'shared' ? access.permissions : [];
  if (Number(current.deviceType) === 3) {
    mqtt.stop();
    form.value = current;
    context.model = {};
    return true;
  }
  const cache = await page.read('cache', () => createModelApi(s.http).cacheJsonThingsModel(text(current.productId)), 'iot:device:query');
  if (!currentLoad(ticket) || !cache) return false;
  try {
    const parsed: unknown = typeof cache.data === 'string' ? JSON.parse(cache.data) : cache.data;
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return false;
    current.cacheThingsModel = parsed;
  } catch {
    return false;
  }
  const runtime = await page.read('runtime', () => api.getDeviceRunningStatus({deviceId:current.deviceId}), 'iot:device:query');
  const status = entity(runtime?.data);
  if (!currentLoad(ticket) || !edit.matches(current) || !Array.isArray(status.thingsModels)
    || (status.deviceId != null && !edit.matches(status))) return false;
  current.thingsModels = entities(status.thingsModels).filter(row =>
    access.kind !== 'shared' || sharedPermission(s, current, text(row.id)));
  form.value = current;
  context.model = {thingsModels:current.thingsModels};
  await mqtt.start([current]);
  return currentLoad(ticket);
}

async function load() {
  const ticket = ++version;
  viewer.value = s.user.user?.userId;
  sourceOwner = undefined;
  sourceStatus = undefined;
  const id = edit.begin();
  mqtt.stop();
  picking.value = false;
  closeConnection();
  sipIdGen.value?.close(false);
  summaryOpen.value = false;
  qr.value = '';
  form.value = defaults();
  context.model = {};
  active.value = 'basic';
  if (id === undefined) return;
  if (id) {
    const result = await page.read('device', () => api.getDevice(id), 'iot:device:query');
    if (!currentLoad(ticket)) return;
    const complete = result && await prepare(entity(result.data), ticket);
    if (!currentLoad(ticket)) return;
    edit.phase.value = complete ? 'ready' : 'failed';
  } else {
    edit.phase.value = 'ready';
  }
  if (ready.value) selectTab(route.query.activeName);
  const values = await page.read('dict:iot_location_way', () => s.dictionary('iot_location_way'));
  if (values && ticket === version) dicts.iot_location_way = values;
}
async function save() {
  if (!canSave.value || page.state.saving) return;
  const data = copy(form.value), ticket = version;
  if (!text(data.deviceName).trim() || !validId(data.productId) || !/^[0-9A-Za-z]{1,32}$/.test(text(data.serialNumber))) {
    return s.ui.error(s.t('iot.invalidDevice'));
  }
  if (Number(data.locationWay) === 3 && (
    !Number.isFinite(Number(data.longitude)) || Math.abs(Number(data.longitude)) > 180 ||
    !Number.isFinite(Number(data.latitude)) || Math.abs(Number(data.latitude)) > 90
  )) return s.ui.error(s.t('iot.invalidLocation'));

  sipIdGen.value?.close(false);
  const update = editing.value;
  if (update) {
    data.isOwner = sourceOwner;
    // 旧的禁用或离线快照不代表用户操作，避免备注保存被当成开关切换。
    if (Number(data.status) === Number(sourceStatus) && [2, 4].includes(Number(sourceStatus))) delete data.status;
  }
  const userId = viewer.value;
  const permission = edit.permission.value;
  const epoch = s.user.epoch;
  let response: Entity | undefined;
  const saved = await page.write(permission, async () => {
    // 写入提示只由仍有效的编辑页呈现，保留请求层原有的会话处理。
    const writer = createDeviceApi(quietHttp(s.http));
    const result = await (update ? writer.updateDevice(data) : writer.addDevice(data));
    if (update && result.data === 0) throw Error(result.msg ?? s.t('request.failed'));
    response = update ? data : entity(result.data);
    // 已提交的写入可能晚于编辑页卸载。只通知同会话且仍有对应权限的列表。
    if (epoch === s.user.epoch && userId === s.user.user?.userId && page.allowed(permission) && page.allowed('iot:device:list')) {
      markDeviceListChanged(s);
    }
  }, false, () => ticket === version && canSave.value);
  if (!saved || !response || ticket !== version) return;
  generatedSip = undefined;
  // 先绑定新增回执，再准备分享权和运行数据。后置读取失败时只允许按此 ID 重读。
  if (!update && !edit.acceptCreated(response)) return;
  edit.phase.value = 'loading';
  mqtt.stop();
  // 保存后以服务端状态和关系重新装载。刷新失败只按原 ID 重读，不能重发新增。
  const id = text(update ? data.deviceId : response.deviceId);
  const latest = await page.read('device', () => api.getDevice(id), 'iot:device:query');
  if (!currentLoad(ticket)) {
    if (ticket === version && page.state.active) edit.phase.value = 'saved';
    return;
  }
  const complete = !!latest && await prepare(entity(latest.data), ticket);
  if (ticket === version && page.state.active) edit.phase.value = complete ? 'ready' : 'saved';
}
function chooseProduct(product: Entity) {
  if (!ready.value || page.state.saving || Number(form.value.status) !== 1) return;
  closeConnection();
  sipIdGen.value?.close(false);
  const current = form.value;
  if (generatedSip && text(current.serialNumber) === generatedSip.serial
    && text(current.productId) !== text(product.productId)) {
    current.serialNumber = generatedSip.previous;
    generatedSip = undefined;
  }
  for (const key of ['productId','productName','deviceType','transport','tenantId','tenantName']) current[key] = product[key];
  picking.value = false;
}
function genSipID() {
  if (ready.value && !page.state.saving && Number(form.value.deviceType) === 3 && Number(form.value.status) === 1
    && page.allowed('iot:device:add')) void sipIdGen.value?.show();
}
function getSipIDData(id: string) {
  const current = form.value;
  if (!ready.value || !page.state.active || page.state.saving || Number(current.deviceType) !== 3
    || Number(current.status) !== 1 || !page.allowed('iot:device:add') || !/^[0-9]{20}$/.test(id)) return;
  const previous = generatedSip?.previous ?? text(current.serialNumber);
  current.serialNumber = id;
  generatedSip = {serial: id, previous};
}
async function generate() {
  if (!ready.value || page.state.saving) return;
  const current = form.value, product = current.productId, serial = current.serialNumber, ticket = version;
  if (Number(current.deviceType) === 3) { genSipID(); return; }
  if (!validId(product) || Number(current.status) !== 1) return;
  const reply = await page.read('serial', () => api.generatorDeviceNum({type:current.transport === 'TCP'?3:1}), 'iot:device:edit');
  if (reply && ticket === version && form.value === current && ready.value && !page.state.saving
    && current.productId === product && current.serialNumber === serial && Number(current.status) === 1) {
    current.serialNumber = reply.data;
  }
}
async function sync(){if(!ready.value||!editing.value)return;const device=copy(form.value),ticket=version;if(await page.write('iot:device:query',()=>api.deviceSynchronization(text(device.serialNumber)),true,()=>ticket===version&&ready.value&&edit.matches(device)))await load();}
function closeConnection(){connectionVersion++;connection.value=undefined;}
async function showConnection(){if(!ready.value||!validId(form.value.deviceId))return;closeConnection();const ticket=version,request=connectionVersion,current=form.value;const result=isSip.value?await page.read('connection',()=>createSipConfigApi(s.http).getSipconfig(text(current.productId),false),'iot:video:query'):await page.read('connection',()=>api.getMqttConnect({deviceId:current.deviceId}),'iot:device:query');if(result&&ticket===version&&request===connectionVersion&&form.value===current)connection.value=entity(result.data);}
const summaryText=computed(()=>{const value=form.value.summary;if(typeof value==='string'){try{return JSON.stringify(JSON.parse(value),null,2);}catch{return value;}}return JSON.stringify(value??{},null,2);}),summaryQr=computed(()=>JSON.stringify({type:1,deviceNumber:form.value.serialNumber,productId:form.value.productId}));
function showSummary(){if(validId(form.value.deviceId)&&page.allowed('iot:device:query'))summaryOpen.value=true;}
async function copyInfo(kind:'summary'|'connection'){if(!page.state.active||(kind==='connection'&&isSip.value&&!page.allowed('iot:video:query'))||!page.allowed('iot:device:query')||!validId(form.value.deviceId)||(kind==='connection'&&!connection.value))return;const ticket=version,epoch=s.user.epoch;let value=summaryText.value;if(kind==='connection'){const keys=isSip.value?['domain','serverSipid','password','port']:form.value.transport==='TCP'?['enrollPackage','port']:form.value.transport==='HTTP'?['clientId','type','username','password','port']:['clientId','username','passwd','subscribeTopic','reportTopic','port'];value=JSON.stringify(Object.fromEntries(keys.map(key=>[key,connection.value![key]])));}try{await copyBrowserText(value);if(ticket===version&&epoch===s.user.epoch&&page.state.active)s.ui.success(s.t('admin.copied'));}catch{if(ticket===version&&epoch===s.user.epoch&&page.state.active)s.ui.warning(s.t('request.failed'));}}
function showQr(){qr.value=JSON.stringify({type:1,deviceNumber:form.value.serialNumber,productId:form.value.productId,productName:form.value.productName});}
function back() {
  const path = '/iot/device';
  const list = s.tags.visited.find(tag => tag.path === path);
  const previous = list && s.router.resolve(list.fullPath);
  void s.router.push({ path, query: { ...previous?.query, pageNum: text(route.query.pageNum) }, hash: previous?.hash });
}
/** 旧query别名只映射内部页签，不改写用户URL；UI、选择与实际挂载共用同一边界。 */
function tabName(value:unknown){const name=text(value);return name==='deviceFuncLog'?'deviceFunction':name;}
function canTab(name:string){return name==='basic'||(ready.value&&validId(form.value.deviceId)&&page.allowed('iot:device:query')&&(name==='runningStatus'?Number(form.value.deviceType)!==3:tabs.value.some(tab=>tab.name===name)));}
function selectTab(value:unknown){const name=tabName(value);active.value=canTab(name)?name:'basic';}
watch(tabs,()=>selectTab(active.value),{flush:'sync'});
watch(()=>Number(form.value.deviceType),type=>{if(type===3)mqtt.stop();},{flush:'sync'});
watch(() => s.user.user?.userId, userId => {
  if (page.state.active && viewer.value !== userId) void load();
});
watch(()=>[route.query.deviceId,route.query.t],()=>void load());watch(()=>route.query.activeName,selectTab);watch(()=>page.allowed('iot:video:query'),allowed=>{if(!allowed&&isSip.value)closeConnection();});page.onStart(()=>{delete dicts.iot_location_way;void load();});defineExpose({form,active,context,mqtt,load,save,chooseProduct,generate,sync,showConnection,connection,showQr,qr,showSummary,summaryOpen,summaryText,summaryQr,copyInfo,back,picking,sipIdGen,genSipID,getSipIDData,closeConnection});

const deviceSections = computed(() => {
  const location = ['locationWay', 'longitude', 'latitude', 'networkAddress'];
  const network = ['networkIp', 'activeTime', 'rssi'];
  return [
    { title: 'iotUi.deviceInfo', icon: Document, items: fields.value.filter(f => !location.includes(f.key) && !network.includes(f.key)) },
    { title: 'iotUi.location', icon: Location, items: fields.value.filter(f => location.includes(f.key)) },
    { title: 'iotUi.network', icon: Connection, items: fields.value.filter(f => network.includes(f.key)) },
  ];
});
</script>

<template>
  <div class="page-grid">
    <header class="page-heading">
      <div>
        <h1>{{ s.t(editing ? 'home.deviceDetails' : 'iotUi.deviceCreate') }}</h1>
        <p>{{ s.t('consoleUi.deviceEdit') }}</p>
      </div>
      <el-button plain :icon="ArrowLeft" @click="back">{{ s.t('iot.back') }}</el-button>
    </header>
    <el-alert v-if="!loadError && (page.state.error || mqtt.state.error)" :title="page.state.error || mqtt.state.error" type="error" />
    <el-alert v-if="Number(form.deviceType)===3 && route.query.activeName==='videoLive'" :title="s.t('sipUi.playerDeferred')" type="info" />
    <section v-if="ready && editing" class="page-card editor-summary">
      <el-icon aria-hidden="true"><MonitorIcon /></el-icon>
      <h2>{{ form.deviceName || s.t('iot.title.device') }}</h2>
      <el-tag v-if="[1,2,3,4].includes(Number(form.status))" round
        :type="Number(form.status)===3 ? 'success' : Number(form.status)===2 ? 'danger' : Number(form.status)===1 ? 'warning' : 'info'">
        {{ s.t('iot.deviceStatus.' + Number(form.status)) }}
      </el-tag>
      <span v-if="form.serialNumber">{{ s.t('iot.field.serialNumber') }} · {{ form.serialNumber }}</span>
      <span v-if="form.productName">{{ s.t('iot.field.productName') }} · {{ form.productName }}</span>
    </section>
    <section class="page-card">
      <el-tabs :model-value="active" @update:model-value="selectTab">
        <el-tab-pane name="basic" :label="s.t('iot.basic')" />
        <el-tab-pane v-if="canTab('runningStatus')" name="runningStatus" :label="s.t('iot.running')" />
        <el-tab-pane v-for="tab in tabs" :key="tab.name" :name="tab.name" :label="s.t(tab.label)" />
      </el-tabs>
      <div v-if="loadError" class="iot-inline">
        <el-alert :title="loadError" type="error" :closable="false" />
        <el-button v-if="retryable" @click="load">{{ s.t('app.retry') }}</el-button>
      </div>
      <p v-else-if="!ready" role="status" aria-busy="true">{{ s.t('app.loading') }}</p>
      <template v-else-if="active==='basic'">
        <div class="console-editor-form">
          <section v-for="group in deviceSections" :key="group.title" class="editor-group">
            <div v-if="group.title==='iotUi.deviceInfo'" class="device-heading">
              <EditorSection :icon="group.icon">{{ s.t(group.title) }}</EditorSection>
              <div class="toolbar">
                <el-button type="primary" plain :disabled="Number(form.status)!==1" @click="picking=true">
                  {{ s.t('iot.selectProduct') }}
                </el-button>
                <el-button v-if="page.allowed('iot:device:add')" :disabled="Number(form.status)!==1" @click="generate">
                  {{ s.t('iot.generateSerial') }}
                </el-button>
                <el-switch v-if="Number(form.status)!==1" :model-value="Number(form.status)===2"
                  @change="form.status=$event?2:4" :active-text="s.t('home.disabled')" />
              </div>
            </div>
            <EditorSection v-else :icon="group.icon">{{ s.t(group.title) }}</EditorSection>
            <AdminFields :model="form" :fields="group.items" :dictionaries="dicts" />
          </section>
        </div>
        <footer v-if="canSave || validId(form.deviceId)" class="editor-actions">
          <template v-if="validId(form.deviceId)">
            <el-button @click="showSummary">{{ s.t('iot.summary') }}</el-button>
            <el-button @click="sync">{{ s.t('iot.sync') }}</el-button>
            <el-button v-if="page.allowed(isSip?'iot:video:query':'iot:device:query')" @click="showConnection">
              {{ s.t('iot.connection') }}
            </el-button>
            <el-button @click="showQr">{{ s.t('iot.qr') }}</el-button>
          </template>
          <el-button v-if="canSave" type="primary" :loading="page.state.saving" @click="save">{{ s.t('app.save') }}</el-button>
        </footer>
        <DeviceMap v-if="validId(form.deviceId)" :devices="[form as DeviceSummary]" />
      </template>
      <Running v-else-if="active==='runningStatus' && canTab('runningStatus')" />
      <Monitor v-else-if="active==='deviceMonitor' && canTab('deviceMonitor')" />
      <Timer v-else-if="active==='deviceTimer' && canTab('deviceTimer')" />
      <Logs v-else-if="active==='deviceLog' && canTab('deviceLog')" />
      <Functions v-else-if="active==='deviceFunction' && canTab('deviceFunction')" />
      <Users v-else-if="active==='deviceUser' && canTab('deviceUser')" />
    </section>
    <SipIdGen ref="sipIdGen" :product="form" @add-gen-event="getSipIDData"/><Products v-if="picking" @select="chooseProduct" @cancel="picking=false"/><el-dialog v-model="summaryOpen" :title="s.t('iot.summary')"><CodeEditor v-if="summaryOpen" :model-value="summaryText" json readonly/><el-button @click="copyInfo('summary')">{{s.t('admin.copy')}}</el-button><DeviceQr v-if="summaryOpen" :value="summaryQr"/></el-dialog><el-dialog :model-value="!!qr" :title="s.t('iot.qr')" @close="qr=''"><DeviceQr v-if="qr" :value="qr"/></el-dialog><el-dialog :model-value="!!connection" :title="s.t('iot.connection')" @close="closeConnection"><AdminFields v-if="connection" :model="connection" :fields="(isSip?['domain','serverSipid','password','port']:Object.keys(connection)).map(key=>({key,label:isSip?'sipUi.'+key:key,rawLabel:!isSip,kind:/password|passwd|secret/i.test(key)?'password':'text',readonly:true}))"/><template #footer><el-button @click="copyInfo('connection')">{{s.t('admin.copy')}}</el-button><el-button @click="closeConnection">{{s.t('app.cancel')}}</el-button></template></el-dialog></div></template>

<style scoped>
.device-heading {
  display:flex; align-items:center; justify-content:space-between;
  gap:8px; margin-bottom:10px; flex-wrap:wrap;
}
.device-heading h3,.device-heading .toolbar { margin:0 }
</style>
