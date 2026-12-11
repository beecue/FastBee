<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../../../core/services';
import { useLiveResource } from '../../../core/live-resource';
import { createMonitorCacheApi } from '../../../api/admin/monitor/cache';
import { entity,entities,text } from '../../../types/admin';
import DataChart from '../../../components/DataChart.vue';
import ResourceState from '../../../components/ResourceState.vue';
const s=useServices(),api=createMonitorCacheApi(s.http),model=useLiveResource(s,'monitor:cache:list',async()=>entity((await api.getCache()).data));
const info=computed(()=>entity(model.value.data?.info)),commands=computed(()=>entities(model.value.data?.commandStats).map(row=>({name:text(row.name),value:Number(row.value)})));
const fields=['redis_version','redis_mode','tcp_port','connected_clients','uptime_in_days','used_memory_human','used_cpu_user_children','maxmemory_human','aof_enabled','rdb_last_bgsave_status','instantaneous_input_kbps','instantaneous_output_kbps'];
</script>
<template><div class="page-grid"><div class="page-heading"><h1>{{s.t('admin.cache')}}</h1><el-button @click="model.load">{{s.t('app.refresh')}}</el-button></div><section class="page-card"><ResourceState :status="model.value.status" :error="model.value.error" @retry="model.load"><el-descriptions :column="2" border><el-descriptions-item v-for="key in fields" :key="key" :label="s.t('fields.'+key)">{{info[key]??s.t('app.unknown')}}</el-descriptions-item><el-descriptions-item :label="s.t('fields.dbSize')">{{model.value.data?.dbSize??s.t('app.unknown')}}</el-descriptions-item></el-descriptions><div class="cache-charts"><DataChart :title="s.t('admin.commandStats')" :data="commands" /><DataChart :title="s.t('admin.memoryUsage')" :data="[{name:text(info.used_memory_human),value:parseFloat(text(info.used_memory_human))}]" /></div></ResourceState></section></div></template>
<style scoped>.cache-charts{display:grid;grid-template-columns:1fr 1fr;gap:16px}@media(max-width:768px){.cache-charts{grid-template-columns:1fr}}</style>
