<script setup lang="ts">
import { ArrowLeft, Connection, Cpu, Document, Lock } from '@element-plus/icons-vue';
import EditorSection from '../../../components/EditorSection.vue';
import {useEditTarget} from '../edit-target';
import { markProductListChanged } from './list-version';
import {ref,reactive,computed,watch,nextTick} from 'vue';import {useRoute} from 'vue-router';import {useServices} from '../../../core/services';import {useIotPage,validId,copy} from '../../../core/iot';import {createProductApi} from '../../../api/iot/product';import {createCategoryApi} from '../../../api/iot/category';import {createProtocolApi} from '../../../api/iot/protocol';import {entity,entities,text,type Entity,type Field,type Dictionary} from '../../../types/admin';import AdminFields from '../../../components/AdminFields.vue';import Things from './product-things-model.vue';import Authorize from './product-authorize.vue';import SipConfig from '../sip/sipconfig.vue';
const s=useServices(),route=useRoute(),api=createProductApi(s.http),page=useIotPage(s,''),form=ref<Entity>({}),active=ref('basic'),options=reactive<Record<string,Entity[]>>({}),dicts=reactive<Dictionary>({});let context=0,restoringAuthorize=false;
const defaults=()=>({productId:0,productName:'',categoryId:null,status:1,isAuthorize:0,deviceType:1,transport:'MQTT',networkMethod:1,vertificateMethod:3,mqttAccount:'',mqttPassword:'',mqttSecret:'',remark:'',imgUrl:''});
const locked=computed(()=>Number(form.value.status)===2),fields=computed<Field[]>(()=>([{key:'productName',label:'iot.field.productName',required:true},{key:'categoryId',label:'iot.field.categoryName',kind:'select',required:true},{key:'deviceType',label:'iot.field.deviceType',kind:'select',dict:'iot_device_type',valueType:'number'},{key:'transport',label:'iot.field.transport',readonly:true},{key:'protocolCode',label:'iot.field.protocolCode',kind:'select'},{key:'networkMethod',label:'iot.field.networkMethod',kind:'select',dict:'iot_network_method',valueType:'number'},{key:'remark',label:'fields.remark',kind:'textarea'},{key:'isAuthorize',label:'iot.authorize',kind:'select',valueType:'number',choices:[{value:0,label:'',labelKey:'iot.no'},{value:1,label:'',labelKey:'iot.yes'}]},{key:'vertificateMethod',label:'iot.field.vertificateMethod',kind:'select',dict:'iot_vertificate_method',valueType:'number'},...['mqttAccount','mqttPassword','mqttSecret'].map(key=>({key,label:'iot.field.'+key,kind:'password' as const,readonly:key==='mqttSecret'})),{key:'imgUrl',label:'iot.field.imgUrl',kind:'image',fileLimit:1,fileSize:1}] as Field[]).map(field=>({...field,readonly:field.readonly||locked.value||(Number(form.value.deviceType)===3&&['isAuthorize','vertificateMethod','mqttAccount','mqttPassword','mqttSecret'].includes(field.key))||(field.key==='isAuthorize'&&page.state.saving)})));
const edit = useEditTarget(s, page, 'product', () => route.query.productId, form);
const { ready, canSave, editing, loadError, retryable } = edit;

async function load() {
  const ticket = ++context;
  const id = edit.begin();
  active.value = text(route.query.activeName) || 'basic';
  form.value = defaults();
  if (id === undefined) return;
  if (id) {
    const response = await page.read('product', () => api.getProduct(id), 'iot:product:query');
    if (ticket !== context || !page.state.active) return;
    const row = entity(response?.data);
    if (edit.matches(row)) {
      form.value = row;
      edit.phase.value = 'ready';
    } else {
      edit.phase.value = 'failed';
    }
  } else {
    edit.phase.value = 'ready';
  }

  if (!editing.value || (active.value === 'sipConfig' && Number(form.value.deviceType) !== 3)) active.value = 'basic';
  // 分类、协议及字典仍可独立返回，后续读取不得清除详情错误。
  const categories = await page.read('categories', () => createCategoryApi(s.http).listShortCategory(), 'iot:category:list');
  if (ticket !== context || !page.state.active) return;
  if (categories) options.categoryId = entities(categories.data).map(row => ({ ...row, id:row.id, label:row.name }));
  const protocols = await page.read('protocols', () => createProtocolApi(s.http).listProtocol({protocolStatus:1}), 'iot:protocol:list');
  if (ticket !== context || !page.state.active) return;
  if (protocols) options.protocolCode = entities(protocols.rows).map(row => ({ ...row, id:row.protocolCode, label:row.protocolName }));
  for (const name of ['iot_device_type','iot_network_method','iot_vertificate_method']) {
    const values = await page.read('dict:' + name, () => s.dictionary(name));
    if (ticket !== context || !page.state.active) return;
    if (values) dicts[name] = values;
  }
}

// 在请求成功时通知列表，用户先行返回也能刷新。过期会话的回执不能影响当前列表。
async function updateAndNotify<T>(permission: string, operation: () => Promise<T>) {
  const epoch = s.user.epoch, userId = s.user.user?.userId;
  const result = await operation();
  if (epoch === s.user.epoch && userId === s.user.user?.userId && page.allowed(permission) && page.allowed('iot:product:list')) {
    markProductListChanged(s);
  }
  return result;
}

async function save() {
  if (!canSave.value || page.state.saving || locked.value) return;
  const payload = copy(form.value), ticket = context;
  if (!text(payload.productName).trim() || !validId(payload.categoryId)) return s.ui.error(s.t('iot.invalidProduct'));
  const category = options.categoryId?.find(row => text(row.id) === text(payload.categoryId));
  if (category) payload.categoryName = category.label;
  const update = editing.value;
  let response: Entity = {};
  const saved = await page.write(edit.permission.value, async () => {
    const reply = await updateAndNotify(edit.permission.value, () => update ? api.updateProduct(payload) : api.addProduct(payload));
    response = entity(reply.data);
  }, false, () => ticket === context && canSave.value && !locked.value);
  if (!saved || ticket !== context) return;
  if (update) form.value = payload;
  else if (edit.acceptCreated(response)) form.value = { ...payload, ...response };
}

async function publish(status:number) {
  if (!ready.value || !editing.value) return;
  const current = copy(form.value), ticket = context;
  const permission = status === 2 ? 'iot:product:add' : 'iot:product:edit';
  let message = s.t('iot.confirmPublish');
  if (status === 1) {
    const result = await page.read('count', () => api.deviceCount(text(current.productId)), 'iot:product:query');
    if (!result || ticket !== context) return;
    message = s.t('iot.confirmUnpublish', {count:Number(result.data ?? 0)});
  }
  if (await page.write('iot:product:add', () => updateAndNotify(permission, () =>
    api.changeProductStatus({productId:current.productId,status,deviceType:current.deviceType})),
    message, () => ticket === context && ready.value && edit.matches(current) && page.allowed(permission))) await load();
}

// 只确认用户在同一份已加载表单上的授权切换，装载和替换对象不会触发更新。
watch(() => [form.value, form.value.isAuthorize] as const, async ([row, value], [previousRow, previous]) => {
  if (row !== previousRow || restoringAuthorize || previous === undefined || !ready.value || !editing.value
    || locked.value || Number(row.deviceType) === 3) return;
  const ticket = context, payload = copy(row);
  const confirmed = await page.write('iot:product:edit', () => updateAndNotify('iot:product:edit', () => api.updateProduct(payload)),
    s.t('iot.confirmAuthorization', {state:s.t(Number(value) === 1 ? 'iot.enabled' : 'iot.disabled')}),
    () => ticket === context && row === form.value && ready.value && !locked.value);
  if (!confirmed && ticket === context && row === form.value && row.isAuthorize === value) {
    restoringAuthorize = true;
    row.isAuthorize = previous;
    await nextTick();
    restoringAuthorize = false;
  }
});
watch(()=>form.value.deviceType,value=>{if(!locked.value)form.value.transport=Number(value)===3?'GB28181':'MQTT';});watch(()=>form.value.protocolCode,value=>{if(text(value).startsWith('MODBUS')){form.value.deviceType=2;form.value.isModbus=true;}else form.value.isModbus=false;});watch(()=>route.query.productId,()=>void load());watch(()=>route.query.activeName,value=>{active.value=text(value)==='sipConfig'&&(!validId(form.value.productId)||Number(form.value.deviceType)!==3)?'basic':text(value)||'basic';});page.onStart(()=>{
  delete options.categoryId;
  delete options.protocolCode;
  for (const name of Object.keys(dicts)) delete dicts[name];
  void load();
});
function back(){s.router.push({path:'/iot/product',query:{pageNum:text(route.query.pageNum)}});}defineExpose({form,active,options,dicts,load,save,publish,back,locked});

const productSections = computed(() => {
  const connection = ['deviceType', 'transport', 'protocolCode', 'networkMethod'];
  const security = ['isAuthorize', 'vertificateMethod', 'mqttAccount', 'mqttPassword', 'mqttSecret'];
  return [
    { title: 'iotUi.productInfo', icon: Document, items: fields.value.filter(f => !connection.includes(f.key) && !security.includes(f.key)) },
    { title: 'iotUi.connection', icon: Connection, items: fields.value.filter(f => connection.includes(f.key)) },
    { title: 'iotUi.security', icon: Lock, items: fields.value.filter(f => security.includes(f.key)) },
  ];
});
</script>

<template>
  <div class="page-grid">
    <header class="page-heading">
      <div>
        <h1>{{ s.t(editing ? 'iotUi.productDetail' : 'iotUi.productCreate') }}</h1>
        <p>{{ s.t('consoleUi.productEdit') }}</p>
      </div>
      <el-button plain :icon="ArrowLeft" @click="back">{{ s.t('iot.back') }}</el-button>
    </header>
    <el-alert v-if="!loadError && page.state.error" :title="page.state.error" type="error" />
    <section v-if="loadError" class="page-card iot-inline">
      <el-alert :title="loadError" type="error" :closable="false" />
      <el-button v-if="retryable" @click="load">{{ s.t('app.retry') }}</el-button>
    </section>
    <section v-else-if="!ready" class="page-card" role="status" aria-busy="true">{{ s.t('app.loading') }}</section>
    <template v-else>
      <section v-if="editing" class="page-card editor-summary">
        <el-icon aria-hidden="true"><Cpu /></el-icon>
        <h2>{{ form.productName || s.t('iot.title.product') }}</h2>
        <el-tag round :type="locked ? 'success' : 'warning'">
          {{ s.t(locked ? 'catalogUi.published' : 'catalogUi.unpublished') }}
        </el-tag>
        <span>P-{{ form.productId }}</span>
        <span v-if="form.transport">{{ form.transport }}</span>
      </section>
      <section class="page-card">
        <el-tabs v-model="active">
          <el-tab-pane name="basic" :label="s.t('iot.basic')" />
          <el-tab-pane name="things" :disabled="!validId(form.productId)" :label="s.t('iot.thingsModel')" />
          <el-tab-pane v-if="Number(form.deviceType)===3" name="sipConfig" :disabled="!validId(form.productId)" :label="s.t('sipUi.config')" />
          <el-tab-pane v-if="Number(form.deviceType)!==3" name="productAuthorize" :disabled="!validId(form.productId)" :label="s.t('iot.authorize')" />
        </el-tabs>
        <template v-if="active==='basic'">
          <fieldset class="console-editor-form" :disabled="locked">
            <section v-for="group in productSections" :key="group.title" class="editor-group">
              <EditorSection :icon="group.icon">{{ s.t(group.title) }}</EditorSection>
              <AdminFields :model="form" :fields="group.items" :dictionaries="dicts" :options="options" />
            </section>
          </fieldset>
          <footer class="editor-actions">
            <el-button v-if="validId(form.productId) && !locked && page.allowed('iot:product:add')" type="primary" plain @click="publish(2)">
              {{ s.t('iot.publish') }}
            </el-button>
            <el-button v-if="locked && page.allowed('iot:product:edit')" type="warning" plain @click="publish(1)">
              {{ s.t('iot.unpublish') }}
            </el-button>
            <el-button v-if="!locked && canSave" type="primary" :loading="page.state.saving" @click="save">{{ s.t('app.save') }}</el-button>
          </footer>
        </template>
        <Things v-else-if="active==='things'" :key="text(form.productId)" :product="form" />
        <SipConfig v-else-if="active==='sipConfig' && Number(form.deviceType)===3 && validId(form.productId)"
          :key="text(form.productId)" :product="form" />
        <Authorize v-else-if="active==='productAuthorize'" :key="text(form.productId)" :product="form" />
      </section>
    </template>
  </div>
</template>

<style scoped>
fieldset { padding:0; margin:0; border:0; min-width:0 }
.editor-actions:empty { display:none }
</style>
