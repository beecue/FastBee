<script setup lang="ts">
import { useId } from 'vue';
import { use, type EChartsCoreOption } from 'echarts/core';
import { LineChart, RadarChart } from 'echarts/charts';
import { RadarComponent } from 'echarts/components';
import Echart from '../../views/bigScreen/components/echart.vue';

use([LineChart, RadarChart, RadarComponent]);
defineProps<{ title: string; period: string; unit: string; note: string; options: EChartsCoreOption }>();
const id = useId();
</script>

<template>
  <section>
    <h2>{{ title }}</h2>
    <p>{{ period }} · {{ unit }} · {{ note }}</p>
    <Echart :id="id" :options="options" height="300px" :aria-label="[title, period, unit, note].join(' · ')" />
  </section>
</template>

<style scoped>
section { min-width: 0; padding: 14px; border-radius: 12px; border: 1px solid var(--border); background: var(--surface); }
h2 { margin: 0; font-size: 16px; }
p { margin: 2px 0 8px; font-size: 12px; color: var(--muted); }
</style>
