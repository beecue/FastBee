<script setup lang="ts">
import { computed } from 'vue';
import ChartFrame from './ChartFrame.vue';
import { labels, weeklyAxes, type ChartProps, type Metric } from './dashboard';

const props = defineProps<ChartProps & { metric: Metric }>();
const copy = computed(() => labels[props.language]);
const caption = computed(() => copy.value[props.metric.key]);
const options = computed(() => ({
  ...weeklyAxes(props, caption.value[1], 'cross'),
  series: [props.metric.expected, props.metric.actual].map((values, index) => ({
    type: 'line', name: copy.value.lines[index], data: [...values], smooth: true, showSymbol: false,
    areaStyle: index === 1 ? { opacity: 0.09 } : undefined,
    animationDuration: 2800, animationEasing: index ? 'quadraticOut' : 'cubicInOut',
  })),
}));
</script>

<template>
  <ChartFrame :title="caption[0]" :period="copy.week" :unit="caption[1]" :note="copy.note" :options="options" />
</template>
