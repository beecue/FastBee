<script setup lang="ts">
import { Files, Monitor, Refresh, Setting } from '@element-plus/icons-vue';
import { useServices } from '../../../core/services';
import { useLiveResource } from '../../../core/live-resource';
import { createMonitorServerApi } from '../../../api/admin/monitor/server';
import { at, entity, entities } from '../../../types/admin';
import MetricChart from '../../../components/MetricChart.vue';
import ResourceState from '../../../components/ResourceState.vue';
const s=useServices(),api=createMonitorServerApi(s.http),model=useLiveResource(s,'monitor:server:list',async()=>entity((await api.getServer()).data));
const resources = [
  { title: 'home.cpu', fields: ['cpu.cpuNum', 'cpu.used', 'cpu.sys', 'cpu.free'], used: ['cpu.used', 'cpu.sys'], free: 'cpu.free' },
  { title: 'home.memory', fields: ['mem.total', 'mem.used', 'mem.free', 'mem.usage'], used: ['mem.used'], free: 'mem.free' },
  { title: 'admin.jvm', fields: ['jvm.total', 'jvm.used', 'jvm.free', 'jvm.usage'], used: ['jvm.used'], free: 'jvm.free' },
];
const details = [
  { title: 'toolsUi.host', icon: Monitor, fields: ['sys.computerName', 'sys.computerIp', 'sys.osName', 'sys.osArch', 'sys.userDir'] },
  { title: 'toolsUi.runtime', icon: Setting, fields: ['jvm.name', 'jvm.version', 'jvm.startTime', 'jvm.runTime', 'jvm.home', 'jvm.inputArgs'] },
];
function read(path: string) {
  return at(model.value.data ?? {}, path);
}
function number(path: string) {
  const value = read(path);
  return value == null || value === '' ? Number.NaN : Number(value);
}
</script>

<template>
  <div class="page-grid">
    <div class="page-heading">
      <div>
        <h1>{{ s.t('admin.server') }}</h1>
        <p>{{ s.t('toolsUi.serverHint') }}</p>
      </div>
      <el-button :icon="Refresh" :loading="model.value.status === 'loading'" @click="model.load">
        {{ s.t('app.refresh') }}
      </el-button>
    </div>
    <ResourceState :status="model.value.status" :error="model.value.error" @retry="model.load">
      <div class="server-charts">
        <section v-for="item in resources" :key="item.title" class="page-card">
          <MetricChart :title="s.t(item.title)" :used="item.used.reduce((sum, path) => sum + number(path), 0)"
            :free="number(item.free)" />
          <dl>
            <div v-for="key in item.fields" :key="key">
              <dt>{{ s.t('fields.' + key) }}</dt>
              <dd>{{ read(key) ?? s.t('app.unknown') }}</dd>
            </div>
          </dl>
        </section>
      </div>
      <div class="server-details">
        <section v-for="group in details" :key="group.title" class="page-card">
          <h2><el-icon><component :is="group.icon" /></el-icon>{{ s.t(group.title) }}</h2>
          <dl>
            <div v-for="key in group.fields" :key="key">
              <dt>{{ s.t('fields.' + key) }}</dt>
              <dd>{{ read(key) ?? s.t('app.unknown') }}</dd>
            </div>
          </dl>
        </section>
      </div>
      <section class="page-card">
        <h2><el-icon><Files /></el-icon>{{ s.t('toolsUi.storage') }}</h2>
        <el-table :data="entities(model.value.data?.sysFiles)">
          <el-table-column v-for="key in ['dirName', 'sysTypeName', 'typeName', 'total', 'free', 'used', 'usage']"
            :key="key" :prop="key" :label="s.t('fields.' + key)" :min-width="key === 'dirName' ? 162 : 110" />
        </el-table>
      </section>
    </ResourceState>
  </div>
</template>

<style scoped>
.server-charts, .server-details { display: grid; gap: 12px; grid-template-columns: repeat(3, minmax(0, 1fr)); }
.server-details { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.server-charts :deep(h3) { margin: 0; font-size: 15px; }
.server-charts { --chart-height: 186px; }
h2 { display: flex; gap: 8px; align-items: center; margin: 0 0 12px; }
h2 .el-icon { color: var(--fb-accent); }
dl { display: grid; margin: 0; font-size: 13px; line-height: 20px; }
dt { color: var(--fb-muted); }
dd { color: var(--fb-text); margin: 0; }
.server-charts dl { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; padding-top: 14px; margin-top: 10px; border-top: 1px solid var(--fb-border); }
.server-charts dd { font-weight: 600; font-size: 18px; font-variant-numeric: tabular-nums; margin-top: 3px; }
.server-details dl > div { display: grid; grid-template-columns: minmax(90px, 26%) minmax(0, 1fr); gap: 8px; padding: 7px 0; border-top: 1px solid var(--fb-border); }
.server-details dd { max-height: 120px; overflow: auto; }
@media (max-width: 800px) {
  .server-charts, .server-details { grid-template-columns: minmax(0, 1fr); }
}
</style>
