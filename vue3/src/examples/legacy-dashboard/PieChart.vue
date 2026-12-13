<script setup lang="ts">
import { computed } from 'vue';
import ChartFrame from './ChartFrame.vue';
import { labels, chartStyle, type ChartProps } from './dashboard';

const props = defineProps<ChartProps>();
const copy = computed(() => labels[props.language]);
const options = computed(() => {
  const style = chartStyle(props.dark);
  const { articles, categories, articleUnit } = copy.value;
  return {
    ...style,
    tooltip: { ...style.tooltip, trigger: 'item', formatter: '{a}<br/>{b} · {c} ' + articleUnit + ' ({d}%)' },
    series: [{
      name: articles, type: 'pie', roseType: 'radius', radius: ['10%', '63%'], center: ['50%', '44%'],
      label: { show: false }, emphasis: { label: { show: true, ...style.textStyle } },
      data: [320, 240, 149, 100, 59].map((value, index) => ({ name: categories[index], value })),
      animationEasing: 'cubicInOut', animationDuration: 2600,
    }],
  };
});
</script>

<template>
  <ChartFrame :title="copy.articles" :period="copy.week" :unit="copy.articleUnit" :note="copy.note" :options="options" />
</template>
