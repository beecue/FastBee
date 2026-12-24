<script setup lang="ts">
import { Clock, Coin, Connection, Cpu, Refresh, SetUp } from '@element-plus/icons-vue';
import { computed } from 'vue';
import { useServices } from '../../../core/services';
import { useLiveResource } from '../../../core/live-resource';
import { createMonitorCacheApi } from '../../../api/admin/monitor/cache';
import { entity,entities,text } from '../../../types/admin';
import DataChart from '../../../components/DataChart.vue';
import ResourceState from '../../../components/ResourceState.vue';
const s=useServices(),api=createMonitorCacheApi(s.http),model=useLiveResource(s,'monitor:cache:list',async()=>entity((await api.getCache()).data));
const info=computed(()=>entity(model.value.data?.info)),commands=computed(()=>entities(model.value.data?.commandStats).map(row=>({name:text(row.name),value:Number(row.value)})));
const metrics = [
  { key: 'dbSize', icon: Coin },
  { key: 'connected_clients', icon: Connection },
  { key: 'used_memory_human', icon: Cpu },
  { key: 'uptime_in_days', icon: Clock },
];
const fields = [
  'redis_version', 'redis_mode', 'tcp_port', 'maxmemory_human', 'used_cpu_user_children',
  'aof_enabled', 'rdb_last_bgsave_status', 'instantaneous_input_kbps', 'instantaneous_output_kbps',
];
const memory = computed(() => {
  const name = text(info.value.used_memory_human);
  return [{ name, value: parseFloat(name) }];
});
</script>

<template>
  <div class="page-grid">
    <div class="page-heading">
      <div>
        <h1>{{ s.t('admin.cache') }}</h1>
        <p>{{ s.t('toolsUi.cacheHint') }}</p>
      </div>
      <el-button :icon="Refresh" :loading="model.value.status === 'loading'" @click="model.load">
        {{ s.t('app.refresh') }}
      </el-button>
    </div>
    <ResourceState :status="model.value.status" :error="model.value.error" @retry="model.load">
      <dl class="cache-metrics">
        <div v-for="item in metrics" :key="item.key" class="page-card">
          <dt><el-icon><component :is="item.icon" /></el-icon>{{ s.t('fields.' + item.key) }}</dt>
          <dd>{{ (item.key === 'dbSize' ? model.value.data?.dbSize : info[item.key]) ?? s.t('app.unknown') }}</dd>
        </div>
      </dl>
      <section class="page-card">
        <h2><el-icon><SetUp /></el-icon>{{ s.t('toolsUi.redis') }}</h2>
        <dl class="redis-info">
          <div v-for="key in fields" :key="key">
            <dt>{{ s.t('fields.' + key) }}</dt>
            <dd>{{ info[key] ?? s.t('app.unknown') }}</dd>
          </div>
        </dl>
      </section>
      <div class="cache-charts">
        <DataChart class="page-card" :title="s.t('admin.commandStats')" :data="commands" />
        <DataChart class="page-card" :title="s.t('admin.memoryUsage')" :data="memory" />
      </div>
    </ResourceState>
  </div>
</template>

<style scoped>
dl, dd { margin: 0; }
.cache-metrics, .redis-info, .cache-charts { display: grid; gap: 12px; grid-template-columns: repeat(4, minmax(0, 1fr)); }
.cache-metrics > div { --tint: var(--fb-accent); }
.cache-metrics > div:nth-child(2) { --tint: #19a38a; }
.cache-metrics > div:nth-child(3) { --tint: #dc932d; }
.cache-metrics > div:nth-child(4) { --tint: #7092c0; }
dt { color: var(--fb-muted); font-size: 13px; }
dd { color: var(--fb-text); font-variant-numeric: tabular-nums; }
.cache-metrics dt, h2 { display: flex; align-items: center; gap: 8px; }
.cache-metrics .el-icon {
  width: 30px;
  height: 30px;
  background: color-mix(in srgb, var(--tint) 10%, var(--fb-surface));
  color: var(--tint);
  border-radius: 8px;
  font-size: 17px;
}
.cache-metrics dd { margin: 6px 0 0 38px; font-size: 23px; font-weight: 600; }
h2 { margin: 0 0 12px; }
h2 .el-icon { color: var(--fb-accent); }
.redis-info { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 0 24px; }
.redis-info > div { display: grid; grid-template-columns: minmax(102px, 40%) minmax(0, 1fr); align-items: baseline; gap: 8px; border-top: 1px solid var(--fb-border); padding: 10px 0; }
.redis-info dd { margin:0; text-align:left; font-size:13px; }
.cache-charts { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.cache-charts :deep(h2) { margin: 0; }
@media (max-width: 1080px) {
  .redis-info, .cache-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 768px) {
  .cache-charts, .redis-info { grid-template-columns: minmax(0, 1fr); }
  .cache-metrics dd { margin-left: 0; font-size: 19px; }
}
</style>
