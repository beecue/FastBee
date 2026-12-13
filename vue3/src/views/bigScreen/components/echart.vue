<script setup lang="ts">
import { onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';
import { init, use, type EChartsType, type EChartsCoreOption } from 'echarts/core';
import { PieChart, BarChart } from 'echarts/charts';
import { TooltipComponent, LegendComponent, GridComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';

use([PieChart, BarChart, TooltipComponent, GridComponent, LegendComponent, CanvasRenderer]);
const props = withDefaults(defineProps<{
  id?: string; className?: string; width?: string; height?: string; options?: EChartsCoreOption;
}>(), { id: 'chart', className: 'chart', width: '100%', height: '100%', options: () => ({}) });
const element = ref<HTMLDivElement>();
let chart: EChartsType | undefined, observer: ResizeObserver | undefined;
function draw() { chart?.setOption(props.options, true); }
function start() {
  if (chart || !element.value) return;
  const instance = chart = init(element.value);
  draw();
  observer = new ResizeObserver(() => { if (instance === chart) instance.resize(); });
  observer.observe(element.value);
}
function stop() {
  observer?.disconnect();
  observer = undefined;
  chart?.dispose();
  chart = undefined;
}
watch(() => props.options, draw, { deep: true, flush: 'post' });
onMounted(start);
onActivated(start);
onDeactivated(stop);
onBeforeUnmount(stop);
</script>
<template><div :id="id" ref="element" :class="className" :style="{ width, height }" role="img" /></template>
