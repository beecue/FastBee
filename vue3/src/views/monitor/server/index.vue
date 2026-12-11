<script setup lang="ts">
import { useServices } from '../../../core/services';
import { useLiveResource } from '../../../core/live-resource';
import { createMonitorServerApi } from '../../../api/admin/monitor/server';
import { at,entity,entities,type Entity } from '../../../types/admin';
import MetricChart from '../../../components/MetricChart.vue';
import ResourceState from '../../../components/ResourceState.vue';
const s=useServices(),api=createMonitorServerApi(s.http),model=useLiveResource(s,'monitor:server:list',async()=>entity((await api.getServer()).data));
const fields=['cpu.cpuNum','cpu.used','cpu.sys','cpu.free','mem.total','mem.used','mem.free','mem.usage','jvm.total','jvm.used','jvm.free','jvm.usage','sys.computerName','sys.computerIp','sys.osName','sys.osArch','jvm.name','jvm.version','jvm.startTime','jvm.runTime','jvm.home','sys.userDir','jvm.inputArgs'];
function number(row:Entity|undefined|null,path:string){return Number(at(row??{},path));}
</script>
<template><div class="page-grid"><div class="page-heading"><h1>{{s.t('admin.server')}}</h1><el-button @click="model.load">{{s.t('app.refresh')}}</el-button></div><section class="page-card"><ResourceState :status="model.value.status" :error="model.value.error" @retry="model.load"><div class="server-charts"><MetricChart :title="s.t('home.cpu')" :used="number(model.value.data,'cpu.used')+number(model.value.data,'cpu.sys')" :free="number(model.value.data,'cpu.free')" /><MetricChart :title="s.t('home.memory')" :used="number(model.value.data,'mem.used')" :free="number(model.value.data,'mem.free')" /><MetricChart :title="s.t('admin.jvm')" :used="number(model.value.data,'jvm.used')" :free="number(model.value.data,'jvm.free')" /></div><el-descriptions :column="2" border><el-descriptions-item v-for="key in fields" :key="key" :label="s.t('fields.'+key)">{{at(model.value.data??{},key)??s.t('app.unknown')}}</el-descriptions-item></el-descriptions><el-table :data="entities(model.value.data?.sysFiles)"><el-table-column v-for="key in ['dirName','sysTypeName','typeName','total','free','used','usage']" :key="key" :prop="key" :label="s.t('fields.'+key)" /></el-table></ResourceState></section></div></template>
<style scoped>.server-charts{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}@media(max-width:768px){.server-charts{grid-template-columns:1fr}}</style>
