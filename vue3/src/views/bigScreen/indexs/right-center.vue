<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../../../core/services';
import type { Entity } from '../../../types/admin';
import Chart from '../components/echart.vue';
import { count, totalFields } from '../screen';
const props = defineProps<{ row: Entity }>();
const { t } = useServices();
const totals = computed(() => totalFields.map(key => ({
  name: t('screen.' + key), value: count(props.row[key]),
})));
const complete = computed(() => totals.value.every(item => item.value !== null));
const options = computed(() => ({
  animation: false, color: ['#82a8ff', '#40d5ac'],
  tooltip: { trigger: 'item', renderMode: 'richText', valueFormatter: (n: unknown) => n + ' ' + t('screen.packet') },
  series: [{ name: t('screen.messages'), type: 'pie', radius: ['65%', '85%'], stillShowZeroSum: false,
    label: { show: false }, itemStyle: { borderColor: '#101827', borderWidth: 3 }, data: totals.value }],
}));
</script>
<template>
  <div class="summary">
    <Chart v-if="complete" id="mqtt-messages" :aria-label="t('screen.messages')" :options="options" />
    <span v-else>{{ t('app.unknown') }}</span>
    <dl><div v-for="item in totals" :key="item.name"><dt>{{ item.name }}</dt><dd>{{ item.value ?? '—' }}</dd></div></dl>
  </div>
</template>
<style scoped>
/* 切换语言时标题可能换行。图表随剩余高度调整，避免画布反过来撑高网格。 */
.summary { display: grid; grid-template-columns: 48% minmax(0, 1fr); grid-template-rows: minmax(0, 1fr); gap: 24px; height: 100%; align-items: center; }
dl { margin: 0; display: grid; gap: 16px; max-height: 100%; overflow: auto; }
dt, span { color: var(--muted); }
dt::before { content: ''; display: inline-block; width: 10px; height: 10px; margin-right: 10px; background: var(--blue); border-radius: 50%; }
div + div dt::before { background: var(--teal); }
dd { font-size: 28px; font-weight: 600; margin: 0; overflow-wrap: anywhere; }
</style>
