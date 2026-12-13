<script setup lang="ts">
import { computed } from 'vue';
import ChartFrame from './ChartFrame.vue';
import { labels, weeklyAxes, type ChartProps } from './dashboard';

const props = defineProps<ChartProps>();
const copy = computed(() => labels[props.language]);
const visits = [
  [79, 52, 200, 334, 390, 330, 220],
  [80, 52, 200, 334, 390, 330, 220],
  [30, 52, 200, 334, 390, 330, 220],
];
const options = computed(() => ({
  ...weeklyAxes(props, copy.value.newVisitis[1], 'shadow'),
  series: visits.map((data, index) => ({
    name: copy.value.pages[index], type: 'bar', stack: 'vistors', barWidth: '60%', data, animationDuration: 6000,
  })),
}));
</script>

<template>
  <ChartFrame :title="copy.visitors" :period="copy.week" :unit="copy.newVisitis[1]" :note="copy.note" :options="options" />
</template>
