<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../../../core/services';
import type { Entity } from '../../../types/admin';
import Chart from '../components/echart.vue';
import { count, statFields } from '../screen';
const props = defineProps<{ row: Entity }>();
const { t } = useServices();
const options = computed(() => ({
  animation: false,
  color: ['#82a8ff', '#40d5ac'],
  tooltip: { trigger: 'axis', renderMode: 'richText', valueFormatter: (n: unknown) => n == null ? '—' : n + ' ' + t('screen.unit') },
  legend: { right: 0, textStyle: { color: '#c3d5ed', fontSize: 14 }, itemWidth: 14, itemHeight: 9 },
  grid: { left: 0, right: 48, top: 32, bottom: 0, containLabel: true },
  xAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#27364a' } }, axisLabel: { color: '#a3b5cc' } },
  yAxis: { type: 'category', inverse: true, data: statFields.map(key => t('screen.' + key)),
    axisTick: { show: false }, axisLabel: { color: '#eef4ff', fontSize: 14 } },
  series: ['count', 'total'].map(key => ({
    name: t('screen.' + key), type: 'bar', barMaxWidth: 10, itemStyle: { borderRadius: [0, 4, 4, 0] },
    label: { show: true, position: 'right', color: '#eef4ff' },
    data: statFields.map(field => count(props.row[field + '_' + key])),
  })),
}));
</script>
<template><Chart id="mqtt-statistics" :aria-label="t('screen.stats')" :options="options" /></template>
