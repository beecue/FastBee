<script setup lang="ts">
import { computed } from 'vue';
import ChartFrame from './ChartFrame.vue';
import { labels, chartStyle, type ChartProps } from './dashboard';

const props = defineProps<ChartProps>();
const copy = computed(() => labels[props.language]);
const spending = [
  [5000, 7000, 12000, 11000, 15000, 14000],
  [4000, 9000, 15000, 15000, 13000, 11000],
  [5500, 11000, 12000, 15000, 12000, 12000],
];
const options = computed(() => {
  const style = chartStyle(props.dark);
  const { departments, purchases, spending: names } = copy.value;
  const lineStyle = { color: style.tooltip.borderColor };
  return {
    ...style,
    // 雷达没有直角坐标轴指示器，按数据项展示该方案的六个部门。
    tooltip: { ...style.tooltip, trigger: 'item', padding: 6, textStyle: { ...style.textStyle, fontSize: 12 },
      valueFormatter: (value: number) => value.toLocaleString(props.language) + ' ' + purchases[1] },
    radar: {
      center: ['50%', '44%'], splitNumber: 8, axisNameGap: 6,
      // 雷达轴名称在画布上排版，显式分行避免长英文超出窄屏。
      axisName: { ...style.textStyle, formatter: (name: string) => name.replace(' ', '\n'), lineHeight: 14 },
      axisLine: { lineStyle }, splitLine: { lineStyle }, splitArea: { show: false },
      indicator: departments.map((name, index) => ({ name, max: index === 0 ? 10000 : 20000 })),
    },
    series: [{
      type: 'radar', symbolSize: 0, areaStyle: { opacity: 0.14 }, animationDuration: 3000,
      data: spending.map((value, index) => ({ name: names[index], value })),
    }],
    // resize 只合并命中的媒体配置，离开窄屏时由默认项恢复半径和字号。
    media: [
      { query: { maxWidth: 355 }, option: { radar: { radius: '42%', axisName: { fontSize: 10 } } } },
      { option: { radar: { radius: '57%', axisName: { fontSize: 12 } } } },
    ],
  };
});
</script>

<template>
  <ChartFrame :title="copy.budget" :period="copy.budgetPeriod" :unit="copy.purchases[1]" :note="copy.note" :options="options" />
</template>
