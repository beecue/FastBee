<script setup lang="ts">
import { computed, ref } from 'vue';
import type { Locale } from '../../types';
import { labels, metrics, type MetricKey } from './dashboard';
import PanelGroup from './PanelGroup.vue';
import LineChart from './LineChart.vue';
import RaddarChart from './RaddarChart.vue';
import PieChart from './PieChart.vue';
import BarChart from './BarChart.vue';

const props = withDefaults(defineProps<{ language?: Locale; dark?: boolean }>(), { language: 'zh-CN', dark: false });
const copy = computed(() => labels[props.language]);
const active = ref<MetricKey>('newVisitis');
const metric = computed(() => metrics.find(item => item.key === active.value) ?? metrics[0]);
</script>

<template>
  <main class="dashboard-example" :class="{ dark }" :lang="language">
    <header><h1>{{ copy.title }}</h1><span>{{ copy.note }}</span></header>
    <PanelGroup :active="active" :language="language" @handle-set-line-chart-data="active = $event" />
    <LineChart :metric="metric" :language="language" :dark="dark" />
    <div class="breakdown">
      <RaddarChart :language="language" :dark="dark" />
      <PieChart :language="language" :dark="dark" />
      <BarChart :language="language" :dark="dark" />
    </div>
  </main>
</template>

<style scoped>
.dashboard-example {
  --accent: var(--el-color-primary, #486ff2);
  --surface: var(--el-bg-color, #fff);
  --border: var(--el-border-color-lighter, #e0e7f0);
  --muted: var(--el-text-color-regular, #536783);
  color: var(--el-text-color-primary, #21334f);
  background: var(--el-bg-color-page, #f3f6fb);
  padding: 12px;
  font: 14px/1.5 system-ui, sans-serif;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}
.dashboard-example.dark {
  --surface: #1c2739;
  --border: #34455f;
  --accent: #8aa7ff;
  --muted: #b2c1d7;
  background: #101a2b;
  color: #e1ebfc;
}
.dashboard-example, .breakdown { display: grid; gap: 12px; grid-template-columns: minmax(0, 1fr); }
header { display: flex; gap: 4px 12px; flex-wrap: wrap; align-items: baseline; }
h1 { margin: 0; font-size: 20px; }
span { color: var(--muted); }
.breakdown { grid-template-columns: repeat(auto-fit, minmax(min(100%, 330px), 1fr)); }
</style>
