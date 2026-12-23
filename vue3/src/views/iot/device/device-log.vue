<script setup lang="ts">
import {inject,watch} from 'vue';import {useServices} from '../../../core/services';import {createAdminList} from '../../../core/admin';import {positiveId} from '../../../core/device-access';import {useIotPage,objectValue} from '../../../core/iot';import {DEVICE_CONTEXT,sharedPermission} from '../../../core/iot-mqtt';import {createEventLogApi} from '../../../api/iot/eventLog';import {entity,entities,text,type Entity,type Field} from '../../../types/admin';import {eventLogValue} from '../../../core/iot-history';import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),context=inject(DEVICE_CONTEXT);if(!context)throw Error(s.t('iot.invalidContext'));const api=createEventLogApi(s.http),page=useIotPage(s,'iot:event:list');
const filters:Field[]=[{key:'logType',label:'iot.field.logType',kind:'select',dict:'iot_event_type',valueType:'number'},{key:'identify',label:'iot.field.identifier'}];
const query=()=>({deviceId:text(context!.device.deviceId)});
const model=createAdminList(s,{title:'iot.logs',pk:'logId',permission:'iot:event',filters,selection:false,dates:true,query:query(),validateQuery:params=>{if(!positiveId(context!.device.deviceId)||!sharedPermission(s,context!.device,'log'))throw Error(s.t('request.forbidden'));params.deviceId=text(context!.device.deviceId);},columns:[{"key":"logType","label":"iot.field.logType","dict":"iot_event_type"},{"key":"mode","label":"iot.mode"},{"key":"identify","label":"iot.field.identify"},{"key":"logValue","label":"iot.field.logValue"},{"key":"createTime","label":"iot.field.createTime"},{"key":"remark","label":"fields.remark"}],list:api.listEventLog});
watch([()=>context!.device.deviceId,()=>sharedPermission(s,context!.device,'log'),()=>model.permitted('list')],()=>{
  model.state.rows=[];
  model.state.total=0;
  model.definition.query=query();
  model.reset();
});
function formatValue(row:Entity){return eventLogValue(objectValue(context!.device.cacheThingsModel??context!.model),row,s.t);}
defineExpose({model,formatValue});
</script><template><AdminGrid :model="model"><template #column-mode="{row}">{{s.t(Number(row.mode)===1?'iot.shadowMode':Number(row.mode)===2?'iot.onlineMode':'iot.otherInformation')}}</template><template #column-logValue="{row}">{{formatValue(row)}}</template><template #column-remark="{row}">{{row.remark??s.t('iot.noRemark')}}</template></AdminGrid></template>
