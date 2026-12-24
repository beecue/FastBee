<script setup lang="ts">
import { computed } from 'vue';
import { Bell, Connection, Cpu, DataAnalysis, Location, Message, Monitor, Odometer } from '@element-plus/icons-vue';
import { useServices } from '../../../core/services';
import { hasNumbers, totalFields, type Readings, type Settings } from '../screen';
import Panel from '../components/item-wrap.vue';
import Overview from './left-top.vue';
import Statistics from './left-center.vue';
import DeviceMap from './center-map.vue';
import Server from './center-bottom.vue';
import StatusMetrics from './right-top.vue';
import Messages from './right-center.vue';
import LogList from './log-list.vue';
const props = defineProps<{ readings: Readings; settings: Settings; paused: boolean }>();
const { t } = useServices();
// 同一份指标只有今日数据时，状态仍有内容，收发环图单独显示空态。
const messages = computed<Readings['metrics']>(() => {
  const reading = props.readings.metrics;
  if (!reading.data || hasNumbers(reading.data, totalFields)) return reading;
  return { ...reading, data: undefined, status: reading.status === 'loading' ? 'loading' : 'empty' };
});
</script>
<template>
  <div class="grid">
    <Panel data-panel="overview" :icon="Cpu" :reading="readings.statistics" :paused="paused" :title="t('screen.overview')" :note="t('screen.inventory')">
      <Overview v-if="readings.statistics.data" :row="readings.statistics.data" />
    </Panel>
    <Panel data-panel="stats" :icon="DataAnalysis" :reading="readings.stats" :paused="paused" :title="t('screen.stats')" :note="t('screen.statsRange')">
      <Statistics v-if="readings.stats.data" :row="readings.stats.data" />
    </Panel>
    <Panel data-panel="monitor" :icon="Odometer" :reading="readings.monitor" :paused="paused" :title="t('screen.monitor')" :note="t('screen.monitorRange')">
      <LogList v-if="readings.monitor.data" :rows="readings.monitor.data" :scroll="settings.ssyjSwiper" />
    </Panel>
    <Panel data-panel="map" :icon="Location" :reading="readings.devices" :paused="paused" :title="t('home.map')" :note="t('screen.mapRange')">
      <DeviceMap v-if="readings.devices.data" :devices="readings.devices.data" />
    </Panel>
    <Panel data-panel="server" :icon="Monitor" :reading="readings.server" :paused="paused" :title="t('home.server')" :note="t('screen.serverRange')">
      <Server v-if="readings.server.data" :row="readings.server.data" />
    </Panel>
    <Panel data-panel="status" :icon="Connection" :reading="readings.metrics" :paused="paused" :title="t('screen.status')" :note="t('screen.statusRange')">
      <StatusMetrics v-if="readings.metrics.data" :row="readings.metrics.data" />
    </Panel>
    <Panel data-panel="messages" :icon="Message" :reading="messages" :paused="paused" :title="t('screen.messages')" :note="t('screen.messageRange')">
      <Messages v-if="messages.data" :row="messages.data" />
    </Panel>
    <Panel data-panel="alerts" :icon="Bell" :reading="readings.alerts" :paused="paused" :title="t('screen.alerts')" :note="t('screen.alertRange')">
      <LogList v-if="readings.alerts.data" :rows="readings.alerts.data" :scroll="settings.sbtxSwiper" reminder />
    </Panel>
  </div>
</template>
<style scoped>
.grid { display: grid; gap: 14px; min-height: 0; grid-template-columns: minmax(0, 1fr) minmax(0, 1.72fr) minmax(0, 1fr); grid-template-rows: repeat(3, minmax(0, 1fr)); grid-auto-flow: column; }
[data-panel=map] { grid-row: span 2; }
[data-panel=messages], [data-panel=monitor] { --panel-accent: var(--teal); }
[data-panel=alerts] { --panel-accent: var(--amber); }
</style>
