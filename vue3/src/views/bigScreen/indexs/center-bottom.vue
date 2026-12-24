<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../../../core/services';
import type { ServerInfo } from '../../../types';
import { count } from '../screen';

const props = defineProps<{ row: ServerInfo }>();
const { t } = useServices();
function usage(used: Array<number | undefined>, free?: number) {
  if (count(free) === null || used.some(n => count(n) === null)) return null;
  const busy = used.reduce<number>((sum, n) => sum + (n ?? 0), 0);
  const total = busy + (free ?? 0);
  return total > 0 ? busy / total * 100 : null;
}
const metrics = computed(() => {
  const { cpu, mem, sysFiles } = props.row;
  return [
    { name: t('home.cpu'), value: usage([cpu?.used, cpu?.sys], cpu?.free) },
    { name: t('screen.memory'), value: count(mem?.usage) ?? usage([mem?.used], mem?.free) },
    { name: t('screen.disk') + ' ' + (sysFiles?.[0]?.dirName ?? ''), value: count(sysFiles?.[0]?.usage) },
  ];
});
const details = computed(() => {
  const { sys, jvm, mem, cpu } = props.row;
  return [
    [t('home.computer'), sys?.computerName], [t('home.ip'), sys?.computerIp],
    [t('home.os'), sys?.osName], [t('home.architecture'), sys?.osArch],
    [t('screen.cores'), cpu?.cpuNum], [t('screen.ram'), mem?.total],
    [t('home.java'), [jvm?.name, jvm?.version].filter(Boolean).join(' ') || undefined],
    [t('home.started'), jvm?.startTime], [t('home.uptime'), jvm?.runTime],
    [t('screen.jvm'), (jvm?.used ?? '—') + ' / ' + (jvm?.total ?? '—')],
  ];
});
</script>
<template>
  <div class="server">
    <dl><div v-for="[label, value] in details" :key="label"><dt>{{ label }}</dt><dd>{{ value ?? '—' }}</dd></div></dl>
    <div class="gauges">
      <div v-for="metric in metrics" :key="metric.name">
        <div>{{ metric.name }} <strong>{{ metric.value == null ? '—' : metric.value.toFixed(1) + '%' }}</strong></div>
        <span><i :style="{ width: Math.min(100, metric.value ?? 0) + '%' }" /></span>
      </div>
    </div>
  </div>
</template>
<style scoped>
.server { height: 100%; display: grid; gap: 26px; grid-template-columns: minmax(0, 1.45fr) minmax(0, 1fr); }
dl { min-height: 0; overflow-y: auto; margin: 0; font-size: 15px; padding-right: 8px; }
dl > div, .gauges div div { display: flex; justify-content: space-between; gap: 14px; }
dl > div { line-height: 22px; }
dt { color: var(--muted); flex-shrink: 0; }
dd { margin: 0; text-align: right; overflow-wrap: anywhere; }
.gauges { display: grid; align-content: space-evenly; overflow: auto; overflow-wrap: anywhere; font-size: 16px; }
span, i { display: block; height: 7px; border-radius: 4px; }
span { margin-top: 9px; background: var(--track); }
i { background: var(--blue); }
.gauges > div:nth-child(2) i { background: var(--teal); }
.gauges > div:nth-child(3) i { background: var(--amber); }
</style>
