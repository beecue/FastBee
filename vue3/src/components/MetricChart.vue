<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref, watch } from 'vue';
import { init, use, type EChartsType } from 'echarts/core';
import { PieChart } from 'echarts/charts';
import { TooltipComponent, LegendComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import { useServices } from '../core/services';
use([PieChart,TooltipComponent,LegendComponent,CanvasRenderer]);
const props = defineProps<{ title: string; used: number; free: number }>(), s = useServices(), element = ref<HTMLElement>();
let chart: EChartsType | undefined, observer: ResizeObserver | undefined;
const valid = computed(() => Number.isFinite(props.used) && Number.isFinite(props.free) && props.used >= 0 && props.free >= 0);
function draw() { if (!element.value || !valid.value) return; chart ??= init(element.value); chart.setOption({ color: ['#486FF2',s.preferences.dark ? '#334155' : '#E9EDF5'], tooltip: { trigger: 'item' }, legend: { bottom: 0, textStyle: { color: s.preferences.dark ? '#dbe2ee' : '#606266' } }, series: [{ type:'pie',radius:['52%','72%'], center:['50%','42%'], label:{show:false},data:[{name:s.t('home.used'),value:props.used},{name:s.t('home.free'),value:props.free}] }] }); }
function dispose() { observer?.disconnect(); chart?.dispose(); chart = undefined; }
function start() { if (!element.value) return; draw(); observer?.disconnect(); observer = new ResizeObserver(() => chart?.resize()); observer.observe(element.value); }
onMounted(start); onActivated(start); onDeactivated(dispose); onBeforeUnmount(dispose);
watch(() => [props.used,props.free,s.preferences.language,s.preferences.dark], draw);
</script>
<template><section><h3>{{ title }}</h3><div v-if="valid" ref="element" class="metric-chart" role="img" :aria-label="title + ': ' + s.t('home.used') + ' ' + used + ', ' + s.t('home.free') + ' ' + free" /><el-empty v-else class="chart-empty" :description="s.t('app.empty')" /></section></template>
<style scoped>
.metric-chart,.chart-empty { height:var(--chart-height,220px); min-width:0 }
.chart-empty { padding:4px 0; --el-empty-image-width:88px }
h3 { text-align:left; margin:0; line-height:22px }
</style>
