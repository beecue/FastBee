<script setup lang="ts">
import {useServices} from '../../../core/services';
import {createIotCatalog} from '../../../core/iot-catalog';
import {createNewsCategoryApi} from '../../../api/iot/newsCategory';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createNewsCategoryApi(s.http),model=createIotCatalog(s,'newsCategory',{list:api.listNewsCategory,fetch:api.getNewsCategory,add:api.addNewsCategory,update:api.updateNewsCategory,remove:api.delNewsCategory});
defineExpose({model});
</script>
<template><AdminGrid :model="model" /></template>
