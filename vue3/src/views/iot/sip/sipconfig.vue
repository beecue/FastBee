<script setup lang="ts">
import {ref,computed,watch} from 'vue';
import {useServices} from '../../../core/services';
import {useIotPage,quietHttp,copy,validId} from '../../../core/iot';
import {createSipConfigApi} from '../../../api/iot/sipConfig';
import {entity,text,type Entity,type Field} from '../../../types/admin';
import AdminFields from '../../../components/AdminFields.vue';
const props=defineProps<{product:Entity}>(),s=useServices(),page=useIotPage(s,'iot:video:query'),api=createSipConfigApi(quietHttp(s.http)),form=ref<Entity>();let version=0;
const scoped=()=>validId(props.product.productId)&&Number(props.product.deviceType)===3;
const locked=computed(()=>Number(props.product.status)===2);
const fields=computed<Field[]>(()=>[
 {key:'isdefault',label:'sipUi.isdefault',kind:'select',valueType:'number',choices:[{value:1,label:'',labelKey:'iot.yes'},{value:0,label:'',labelKey:'iot.no'}]},
 {key:'ip',label:'sipUi.ip',readonly:true},{key:'port',label:'sipUi.port',readonly:true},
 {key:'domain',label:'sipUi.domain',required:true},{key:'serverSipid',label:'sipUi.serverSipid',required:true},{key:'password',label:'sipUi.password',kind:'password',required:true}
].map(field=>({...field,readonly:field.readonly||locked.value||!page.allowed(validId(form.value?.id)?'iot:video:edit':'iot:video:add')})) as Field[]);
function invalidate(){version++;page.invalidate();page.state.error='';form.value=undefined;}
async function load(){invalidate();if(!scoped())return;const ticket=version,id=text(props.product.productId);let result=await page.read('config',()=>api.getSipconfig(id,false));if(!result||ticket!==version)return;if(!result.data)result=await page.read('defaults',()=>api.getSipconfig(id,true));if(result&&ticket===version&&scoped())form.value=copy(entity(result.data));}
async function save(){if(!form.value||locked.value||!scoped())return;const current=form.value,data={...copy(current),productId:props.product.productId,isdefault:current.isdefault??0},ticket=version;if(['domain','serverSipid','password'].some(key=>!text(current[key]).trim()))return s.ui.error(s.t('sipUi.invalidConfig'));const editing=validId(current.id);if(await page.write(editing?'iot:video:edit':'iot:video:add',()=>editing?api.updateSipconfig(data):api.addSipconfig(data),false,()=>ticket===version&&form.value===current&&scoped()&&!locked.value))await load();}
watch(()=>[props.product.productId,props.product.deviceType,props.product.status,props.product.tenantId],()=>void load());watch(()=>page.allowed(),allowed=>{if(!allowed)invalidate();});page.onStart(()=>void load());defineExpose({form,load,save,locked});
</script>
<template><section class="console-editor-form"><el-alert v-if="page.state.error" :title="page.state.error" type="error"/><p class="editor-notice">{{s.t('sipUi.accessWay')}}: GB28181</p><AdminFields v-if="form" :model="form" :fields="fields"/><footer class="editor-actions" v-if="form&&!locked&&page.allowed(validId(form.id)?'iot:video:edit':'iot:video:add')"><el-button type="primary" :loading="page.state.saving" @click="save">{{s.t('app.save')}}</el-button></footer></section></template>
