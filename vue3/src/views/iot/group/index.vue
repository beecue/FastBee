<script setup lang="ts">
import {useServices} from '../../../core/services';
import {createIotCatalog} from '../../../core/iot-catalog';
import {createGroupApi} from '../../../api/iot/group';
import AdminGrid from '../../../components/AdminGrid.vue';
import {ref} from 'vue';import type {Entity} from '../../../types/admin';import DeviceList from './device-list.vue';
const s=useServices(),api=createGroupApi(s.http),model=createIotCatalog(s,'group',{list:api.listGroup,fetch:api.getGroup,add:api.addGroup,update:api.updateGroup,remove:api.delGroup});
const binding=ref<Entity>();function mine(value:boolean){model.state.query.userId=value?s.user.user?.userId:null;model.search();}
defineExpose({model,binding,mine});
</script>
<template><AdminGrid :model="model"><template #query-extra><el-checkbox v-if="!s.user.roles.includes('tenant')&&!s.user.roles.includes('general')" @change="(value:unknown)=>mine(value===true)">{{s.t('iot.myGroups')}}</el-checkbox></template><template #actions="{row}"><el-button v-if="model.permitted('iot:device:query')" @click="s.router.push({path:'/iot/device',query:{t:Date.now(),groupId:String(row.groupId)}})">{{s.t('iot.devices')}}</el-button><el-button v-if="model.permitted('iot:group:add')" @click="binding=row">{{s.t('iot.bindDevices')}}</el-button></template><DeviceList v-if="binding" :group="binding" @close="binding=undefined" @saved="model.load"/></AdminGrid></template>
