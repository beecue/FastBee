<script setup lang="ts">
import {useServices} from '../../../core/services';
import {createIotCatalog} from '../../../core/iot-catalog';
import {createClientDetailsApi} from '../../../api/iot/clientDetails';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createClientDetailsApi(s.http),model=createIotCatalog(s,'clientDetails',{list:api.listClientDetails,fetch:api.getClientDetails,add:api.addClientDetails,update:api.updateClientDetails,remove:api.delClientDetails});
defineExpose({model});
</script>
<template><AdminGrid :model="model"><template #column-authorizedGrantTypes="{row}"><div v-for="grant in String(row.authorizedGrantTypes??'').split(',').filter(Boolean)" :key="grant">{{['client_credentials','password','authorization_code','implicit','refresh_token'].includes(grant)?s.t('iot.grantType.'+grant):grant}}</div></template><template #column-autoapprove="{row}">{{String(row.autoapprove)==='true'?s.t('iot.yes'):String(row.autoapprove)==='false'?s.t('iot.no'):row.autoapprove}}</template><template #actions><el-button disabled>{{s.t('admin.remove')}}</el-button></template></AdminGrid></template>
