<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../../../core/services';
import type { DeviceStatistics } from '../../../types';
import { count } from '../screen';
const props = defineProps<{ row: DeviceStatistics }>();
const { t } = useServices();
const total = computed(() => count(props.row.deviceCount));
const online = computed(() => count(props.row.deviceOnlineCount));
const offline = computed(() => total.value !== null && online.value !== null && total.value >= online.value
  ? total.value - online.value : null);
</script>
<template>
  <dl>
    <div><dt>{{ t('home.devices') }}</dt><dd>{{ total ?? '—' }}</dd></div>
    <div><dt>{{ t('home.online') }}</dt><dd>{{ online ?? '—' }}</dd></div>
    <div><dt>{{ t('home.offline') }}</dt><dd>{{ offline ?? '—' }}</dd></div>
    <div><dt>{{ t('home.alerts') }}</dt><dd>{{ count(row.alertCount) ?? '—' }}</dd></div>
  </dl>
</template>
<style scoped>
dl { margin: 0; display: grid; height: 100%; grid-template-columns: repeat(2, minmax(0,1fr)); gap: 10px; }
div { display: grid; align-content: center; padding: 0 16px; background: var(--surface); border-radius: 6px; min-height: 0;
  color: var(--blue); background: color-mix(in srgb, currentColor 9%, var(--panel)); }
dt { color: #c6d4ed; font-size: 16px; }
dd { margin: 0; font-size: 30px; font-weight: 650; overflow: auto; }
div:nth-child(2) { color: var(--teal); }
div:nth-child(3) { color: var(--amber); }
div:nth-child(4) { color: var(--red); }
</style>
