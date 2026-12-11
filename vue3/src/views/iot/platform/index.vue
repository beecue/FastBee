<script setup lang="ts">
import {useServices} from '../../../core/services';
import {createIotCatalog} from '../../../core/iot-catalog';
import {createPlatformApi} from '../../../api/iot/platform';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createPlatformApi(s.http),model=createIotCatalog(s,'platform',{list:api.listPlatform,fetch:api.getPlatform,add:api.addPlatform,update:api.updatePlatform,remove:api.delPlatform});
defineExpose({model});
</script>
<template><AdminGrid :model="model" /></template>
