<script setup lang="ts">
import {useServices} from '../../../core/services';
import {createIotCatalog} from '../../../core/iot-catalog';
import {createLogApi} from '../../../api/iot/log';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createLogApi(s.http),model=createIotCatalog(s,'log',{list:api.listLog,fetch:api.getLog,add:api.addLog,update:api.updateLog,remove:api.delLog});
defineExpose({model});
</script>
<template><AdminGrid :model="model" /></template>
