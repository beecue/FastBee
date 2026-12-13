<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref } from 'vue';
import type { Locale } from '../../types';
import { labels, metrics, type MetricKey } from './dashboard';

const props = defineProps<{ active: MetricKey; language: Locale }>();
const emit = defineEmits<{ handleSetLineChartData: [key: MetricKey] }>();
const copy = computed(() => labels[props.language]);
const elapsed = ref(0);
const duration = Math.max(...metrics.map(item => item.duration));
let frame: number | undefined;
let startTime: number | undefined;

function advance(time: number) {
  startTime ??= time - elapsed.value;
  elapsed.value = Math.min(duration, time - startTime);
  frame = elapsed.value < duration ? requestAnimationFrame(advance) : undefined;
}
function start() {
  if (frame !== undefined || elapsed.value >= duration) return;
  if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) elapsed.value = duration;
  else frame = requestAnimationFrame(advance);
}
function stop() {
  if (frame !== undefined) cancelAnimationFrame(frame);
  frame = startTime = undefined;
}
onMounted(start);
onActivated(start);
onDeactivated(stop);
onBeforeUnmount(stop);
</script>

<template>
  <div class="metrics">
    <button v-for="item in metrics" :key="item.key" type="button" :aria-pressed="active === item.key"
      :aria-label="[...copy[item.key], item.total.toLocaleString(language)].join(' ')"
      @click="emit('handleSetLineChartData', item.key)">
      <span>{{ copy[item.key][0] }}</span>
      <strong>{{ Math.round(item.total * Math.min(elapsed / item.duration, 1)).toLocaleString(language) }}</strong>
      <small>{{ copy[item.key][1] }}</small>
    </button>
  </div>
</template>

<style scoped>
.metrics { display: grid; gap: 12px; grid-template-columns: repeat(4, minmax(0, 1fr)); }
button {
  padding: 14px; border: 1px solid var(--border); border-radius: 12px;
  background: var(--surface); color: inherit; font: inherit; font-variant-numeric: inherit;
  text-align: start; cursor: pointer; overflow-wrap: anywhere; min-width: 0;
}
button:hover, button[aria-pressed="true"] { border-color: var(--accent); }
button[aria-pressed="true"] { box-shadow: inset 0 3px var(--accent); }
button:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
span { display: block; color: var(--muted); }
strong { font-size: clamp(18px, 2.2vw, 25px); margin-inline-end: 6px; }
small { color: var(--muted); }
@media (max-width: 900px) { .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 380px) { .metrics { grid-template-columns: minmax(0, 1fr); } }
</style>
