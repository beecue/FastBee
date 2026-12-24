<script setup lang="ts">
import EditorDrawer from '../../../components/EditorDrawer.vue';
import {ref,reactive,computed,watch} from 'vue';
import {useServices} from '../../../core/services';
import {useIotPage,quietHttp,validId} from '../../../core/iot';
import {createChannelApi} from '../../../api/iot/channel';
import {regionData,generationPayload} from '../../../core/sip';
import {useSipList} from './list-state';
import {text,type Entity,type Field,type Dictionary} from '../../../types/admin';
import AdminFields from '../../../components/AdminFields.vue';import DictTag from '../../../components/DictTag.vue';import Pagination from '../../../components/Pagination.vue';import Products from './product-list.vue';
const props=defineProps<{product?:Entity}>(),s=useServices(),page=useIotPage(s,'iot:video:list'),api=createChannelApi(quietHttp(s.http)),query=ref<Entity>({pageNum:1,pageSize:10,deviceSipId:null,deviceChannelId:null,status:null}),selected=ref<Entity[]>([]),form=ref<Entity>(),open=ref(false),picking=ref(false),dicts=reactive<Dictionary>({});let version=0;
const general=computed(()=>s.user.roles.includes('general'));
const filters:Field[]=[{key:'deviceSipId',label:'sipUi.deviceSipId'},{key:'channelSipId',label:'sipUi.channelSipId'},{key:'status',label:'fields.status',kind:'select',dict:'sip_gen_status'}];
const fields:Field[]=[{key:'deviceType',label:'sipUi.deviceType',kind:'select',dict:'video_type'},{key:'channelType',label:'sipUi.channelType',kind:'select',dict:'channel_type'},{key:'productName',label:'iot.field.productName',readonly:true},{key:'createNum',label:'sipUi.createNum',kind:'number',minimum:1,maximum:10}];
function close(){version++;page.invalidate();page.state.error='';form.value=undefined;open.value=false;picking.value=false;}
const {rows,total,load,clear,state:listState}=useSipList(s,()=>api.listChannel({
  ...query.value,...(validId(props.product?.productId)?{productId:props.product!.productId}:{})
}));
watch(rows,()=>{selected.value=[];},{flush:'sync'});
function reset(){query.value={pageNum:1,pageSize:10,deviceSipId:null,deviceChannelId:null,status:null};void load();}
function add(){if(!page.state.active||!page.allowed('iot:video:add')||general.value)return;close();open.value=true;form.value={city:[],deviceType:'',channelType:'',createNum:1,remark:'',area:''};}
function chooseProduct(product:Entity){if(!open.value||!picking.value||!form.value||!page.state.active||!page.allowed('iot:video:add')||general.value||Number(product.deviceType)!==3||Number(product.status)!==2)return;for(const key of ['productId','productName','tenantId','tenantName'])form.value[key]=product[key];picking.value=false;}
async function save(){if(!open.value||!form.value||general.value)return;const current=form.value,ticket=version,data=generationPayload(current);if(!data||!validId(current.productId)||!dicts.video_type?.some(row=>text(row.dictValue)===text(current.deviceType))||!dicts.channel_type?.some(row=>text(row.dictValue)===text(current.channelType)))return s.ui.error(s.t('sipUi.invalidGeneration'));if(await page.write('iot:video:add',()=>api.addChannel(Number(data.createNum),data),false,()=>ticket===version&&form.value===current&&open.value&&!general.value)){close();await load();}}
function selectable(row:Entity){return !general.value&&Number(row.status)!==2;}
async function remove(){const values=[...selected.value],ticket=version;if(!values.length||values.some(row=>!selectable(row)||!rows.value.includes(row)||!validId(row.id)))return;if(await page.write('iot:video:remove',()=>api.delChannel(values.map(row=>text(row.id)).join(',')),true,()=>ticket===version&&!general.value&&values.every(row=>rows.value.includes(row)&&selectable(row))))await load();}
function viewDevice(row:Entity){if(page.state.active&&page.allowed()&&rows.value.includes(row)&&text(row.deviceSipId))s.router.push({path:'/iot/device',query:{t:Date.now(),sn:text(row.deviceSipId)}});}
const dictionaryPage=useIotPage(s,'iot:video:list'),dictError=ref('');
const dictionaryNames=['sip_gen_status','video_type','channel_type'];
let dictionaryVersion=0;
async function dictionaries(){
  if(!dictionaryPage.state.active)return;
  const ticket=++dictionaryVersion;
  dictionaryPage.invalidate();
  dictError.value='';
  for(const name of dictionaryNames){
    const values=await dictionaryPage.read('dict:'+name,()=>s.dictionary(name));
    if(ticket!==dictionaryVersion||!dictionaryPage.state.active)return;
    if(values)dicts[name]=values;
    else if(dictionaryPage.state.error)dictError.value=dictionaryPage.state.error;
  }
}
watch(()=>dictionaryPage.state.active,active=>{
  if(active)return;
  dictionaryVersion++;
  dictError.value='';
  for(const name of dictionaryNames)delete dicts[name];
},{flush:'sync'});
watch(()=>props.product?.productId,()=>{close();clear();void load();});
watch(()=>s.preferences.language,()=>void dictionaries());
watch(()=>page.allowed('iot:video:add')&&!general.value,value=>{if(!value)close();});
page.onStart(close);
dictionaryPage.onStart(()=>void dictionaries());
defineExpose({query,rows,selected,total,form,open,picking,dicts,load,reset,add,close,save,chooseProduct,selectable,remove,viewDevice});
</script>
<template><div class="page-grid"><div class="page-heading"><div><h1>{{s.t('sipUi.title')}}</h1><p>{{ s.t('consoleUi.sip') }}</p></div></div><el-alert v-if="page.state.error" :title="page.state.error" type="error"/>
<el-alert v-if="listState.error" :title="listState.error" type="error" :closable="false"/>
<div v-if="dictError" class="iot-inline">
  <el-alert :title="dictError" type="error" :closable="false"/>
  <el-button @click="dictionaries">{{s.t('app.retry')}}</el-button>
</div>
<section class="filter-panel">
  <div class="filter-row">
    <AdminFields filter :model="query" :fields="filters" :dictionaries="dicts" @submit.prevent="query.pageNum=1;load()" />
    <div class="query-actions">
      <el-button type="primary" plain @click="query.pageNum=1;load()">{{s.t('admin.search')}}</el-button>
      <el-button text @click="reset">{{s.t('admin.reset')}}</el-button>
    </div>
  </div>
  <div v-if="page.allowed('iot:video:add') || page.allowed('iot:video:remove')" class="admin-toolbar">
    <div class="action-group">
      <el-button v-if="page.allowed('iot:video:add')" :disabled="general" @click="add">{{s.t('sipUi.generate')}}</el-button><el-button type="danger" plain v-if="page.allowed('iot:video:remove')" :disabled="general||!selected.length" @click="remove">{{s.t('admin.remove')}}</el-button>
    </div>
  </div>
</section>
<section class="page-card table-panel"><el-table :data="rows" v-loading="listState.loading>0" :element-loading-text="s.t('app.loading')" :aria-busy="listState.loading>0" @selection-change="selected=$event"><el-table-column type="selection" :selectable="selectable"/><el-table-column min-width="184" :label="s.t('sipUi.deviceSipId')"><template #default="{row}"><el-button link @click="viewDevice(row)">{{row.deviceSipId}}</el-button></template></el-table-column><el-table-column min-width="184" prop="channelSipId" :label="s.t('sipUi.channelSipId')"/><el-table-column :label="s.t('fields.status')"><template #default="{row}"><DictTag :options="dicts.sip_gen_status??[]" :value="row.status"/></template></el-table-column><el-table-column prop="productName" :label="s.t('iot.field.productName')"/><el-table-column v-for="key in ['deviceType','channelType']" :key="key" :label="s.t('sipUi.'+key)"><template #default="{row}"><DictTag :options="dicts[key==='deviceType'?'video_type':'channel_type']??[]" :value="text(row[key])"/></template></el-table-column><el-table-column prop="citycode" :label="s.t('sipUi.region')"/><el-table-column min-width="168" prop="registerTime" :label="s.t('sipUi.registerTime')"/></el-table><Pagination :total="total" :page="Number(query.pageNum)" :limit="Number(query.pageSize)" @update:page="query.pageNum=$event" @update:limit="query.pageSize=$event" @pagination="load"/></section><EditorDrawer :size="560" :busy="page.state.saving" :model-value="open" :title="s.t('sipUi.generate')" @update:model-value="(value:boolean)=>{if(!value)close();}"><template v-if="form"><el-form label-position="top"><el-form-item :label="s.t('sipUi.region')"><el-cascader :model-value="form.city as string[]" :options="regionData" @update:model-value="form!.city=$event"/></el-form-item></el-form><AdminFields :model="form" :fields="fields" :dictionaries="dicts">
  <template #after-productName><el-button class="editor-field-action" type="primary" plain @click="picking=true">{{s.t('iot.selectProduct')}}</el-button></template>
</AdminFields><Products v-if="picking" :key="version" :product-name="text(form.productName)" @product-event="chooseProduct" @cancel="picking=false"/></template><template #footer><el-button :disabled="page.state.saving" @click="close">{{s.t('app.cancel')}}</el-button><el-button type="primary" :loading="page.state.saving" :disabled="!form||general" @click="save">{{s.t('sipUi.generate')}}</el-button></template></EditorDrawer></div></template>
