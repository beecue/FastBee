<script setup lang="ts">
import {useServices} from '../../../core/services';
import {createIotCatalog} from '../../../core/iot-catalog';
import {createCategoryApi} from '../../../api/iot/category';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createCategoryApi(s.http),model=createIotCatalog(s,'category',{list:api.listCategory,fetch:api.getCategory,add:api.addCategory,update:api.updateCategory,remove:api.delCategory});
defineExpose({model});
</script>
<template><AdminGrid :model="model" /></template>
