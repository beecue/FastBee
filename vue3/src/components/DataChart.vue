<script setup lang="ts">
import { onMounted,onActivated,onDeactivated,onBeforeUnmount,ref,watch } from 'vue';
import { init,use,type EChartsType } from 'echarts/core';
import { PieChart } from 'echarts/charts';
import { TooltipComponent,LegendComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
const props=defineProps<{title:string;data:Array<{name:string;value:number}>}>(),element=ref<HTMLElement>();
use([PieChart,TooltipComponent,LegendComponent,CanvasRenderer]);
let chart:EChartsType|undefined,observer:ResizeObserver|undefined,active=false;
function draw(){if(!active||!element.value)return;chart??=init(element.value);chart.setOption({tooltip:{trigger:'item',renderMode:'richText'},legend:{bottom:0},series:[{type:'pie',radius:['45%','70%'],data:props.data.filter(item=>Number.isFinite(item.value)&&item.value>=0)}]});}
function start(){active=true;draw();observer?.disconnect();if(element.value){observer=new ResizeObserver(()=>chart?.resize());observer.observe(element.value);}}
function stop(){active=false;observer?.disconnect();chart?.dispose();chart=undefined;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);watch(()=>props.data,draw,{deep:true});
</script>
<template><section><h2>{{title}}</h2><div ref="element" class="data-chart" role="img" :aria-label="title" /></section></template>
<style scoped>.data-chart{height:320px;min-width:0}</style>
