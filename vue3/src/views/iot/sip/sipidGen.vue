<script setup lang="ts">
import EditorDrawer from '../../../components/EditorDrawer.vue';
import {ref,reactive,watch,onDeactivated,onBeforeUnmount} from 'vue';
import {useServices} from '../../../core/services';
import {useIotPage,quietHttp,validId} from '../../../core/iot';
import {createChannelApi} from '../../../api/iot/channel';
import {regionData,generationPayload} from '../../../core/sip';
import {text,type Entity,type Field,type Dictionary} from '../../../types/admin';
import AdminFields from '../../../components/AdminFields.vue';
const props=defineProps<{product:Entity}>(),emit=defineEmits<{addGenEvent:[id:string];cancel:[]}>(),s=useServices(),page=useIotPage(s,'iot:video:add'),api=createChannelApi(quietHttp(s.http)),open=ref(false),form=ref<Entity>({}),dicts=reactive<Dictionary>({});let version=0;
const scoped=()=>Number(props.product.deviceType)===3&&Number(props.product.status)===1&&validId(props.product.productId)&&page.allowed('iot:device:add');
const fields:Field[]=[{key:'deviceType',label:'sipUi.deviceType',kind:'select',dict:'video_type'},{key:'channelType',label:'sipUi.channelType',kind:'select',dict:'channel_type'},{key:'createNum',label:'sipUi.createNum',kind:'number',minimum:1,maximum:10}];
function close(notify=true){version++;page.invalidate();page.state.error='';open.value=false;form.value={};if(notify)emit('cancel');}
async function show(){if(!page.state.active||!scoped())return;close(false);open.value=true;form.value={city:[],deviceType:'',channelType:'',createNum:1};const ticket=version;for(const name of ['video_type','channel_type']){const values=await page.read('dict:'+name,()=>s.dictionary(name));if(values&&ticket===version)dicts[name]=values.filter(row=>name==='video_type'?text(row.dictValue)!=='600':!['600','601'].includes(text(row.dictValue)));}}
async function submit() {
  if (!open.value || !scoped()) return;
  const current = form.value, data = generationPayload(current), ticket = version;
  const device = props.product, productId = device.productId, serial = device.serialNumber;
  const editDeviceId = device.deviceId;
  const editing = validId(editDeviceId);
  const active = () => ticket === version && open.value && form.value === current && scoped()
    && props.product === device && device.productId === productId && device.serialNumber === serial
    && device.deviceId === editDeviceId && (!editing || (page.allowed('iot:device:edit') && page.allowed('iot:device:query')));
  if (!data || !dicts.video_type?.some(row => text(row.dictValue) === text(current.deviceType))
    || !dicts.channel_type?.some(row => text(row.dictValue) === text(current.channelType))) {
    return s.ui.error(s.t('sipUi.invalidGeneration'));
  }
  if (!active() || (!editing && editDeviceId != null && editDeviceId !== 0)) return;
  let generated = '';
  const saved = await page.write('iot:video:add', async () => {
    const result = await api.addChannel(Number(data.createNum), {...data, productId, ...(editing ? {editDeviceId} : {})});
    if (typeof result.data !== 'string' || !/^[0-9]{20}$/.test(result.data)) throw Error(s.t('sipUi.emptyGeneratedId'));
    generated = result.data;
  }, false, active);
  if (saved && active()) {
    emit('addGenEvent', generated);
    close(false);
  }
}
watch(()=>[props.product.deviceId,props.product.productId,props.product.deviceType,props.product.status,props.product.tenantId,props.product.serialNumber],()=>close(),{flush:"sync"});watch(()=>page.allowed()&&page.allowed('iot:device:add'),value=>{if(!value)close();});onDeactivated(()=>close());onBeforeUnmount(()=>close(false));page.onStart(()=>close(false));defineExpose({open,form,dicts,show,close,submit});
</script>
<template><EditorDrawer :size="560" :busy="page.state.saving" :model-value="open" :title="s.t('sipUi.generate')" @update:model-value="(value:boolean)=>{if(!value)close();}"><el-alert v-if="page.state.error" :title="page.state.error" type="error"/><template v-if="open"><el-form label-position="top"><el-form-item :label="s.t('sipUi.region')"><el-cascader :model-value="form.city as string[]" :options="regionData" :props="{checkStrictly:false}" @update:model-value="form.city=$event"/></el-form-item></el-form><AdminFields :model="form" :fields="fields.map(field=>({...field,readonly:field.key==='channelType'&&!form.deviceType}))" :dictionaries="dicts"/></template><template #footer><el-button @click="close()">{{s.t('app.cancel')}}</el-button><el-button type="primary" :disabled="!scoped()" :loading="page.state.saving" @click="submit">{{s.t('sipUi.generate')}}</el-button></template></EditorDrawer></template>
