<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, ref, watch } from 'vue';
import { useServices } from '../../../core/services';
import type { Entity } from '../../../types/admin';
const props = defineProps<{ rows: Entity[]; scroll: boolean; reminder?: boolean }>();
const { t } = useServices();
const offset = ref(0), hover = ref(false), active = ref(true);
const entries = computed(() => props.rows.map((row, i) => ({ row, index: i + 1 })));
const visible = computed(() => entries.value.slice(offset.value).concat(entries.value.slice(0, offset.value)));
function kind(type: unknown) {
  return /^[1-6]$/.test(String(type)) ? t('screen.type' + type) : String(type ?? '—');
}
let timer: ReturnType<typeof setInterval> | undefined;
function stop() { clearInterval(timer); }
watch([() => props.rows, () => props.scroll, hover, active], () => {
  stop();
  if (!props.scroll || props.rows.length < 4) { offset.value = 0; return; }
  if (!active.value || hover.value) return;
  offset.value %= props.rows.length;
  timer = setInterval(() => { offset.value = (offset.value + 1) % props.rows.length; }, 3000);
}, { immediate: true });
onDeactivated(() => { active.value = false; stop(); });
onActivated(() => { active.value = true; });
onBeforeUnmount(stop);
</script>
<template>
  <ol @mouseenter="hover = true" @mouseleave="hover = false" @focusin="hover = true" @focusout="hover = false" tabindex="0">
    <li v-for="{ row, index } in visible" :key="index">
      <strong>{{ String(index).padStart(2, '0') }}</strong>
      <div>
        <div><b>{{ row.serialNumber ?? '—' }}</b><time>{{ row.createTime ?? '—' }}</time></div>
        <div>
          <span>{{ row.identify ?? '—' }}</span>
          <em v-if="reminder">{{ t('screen.code') }} {{ row.resultCode ?? '—' }}</em>
          <em v-else>{{ kind(row.logType) }}</em>
          <b>{{ reminder ? (row.funValue ?? '—') : (row.logValue ?? '—') }}</b>
        </div>
      </div>
    </li>
  </ol>
</template>
<style scoped>
ol { margin: 0; padding: 0; list-style: none; height: 100%; overflow-y: auto; }
li { display: grid; grid-template-columns: 32px minmax(0,1fr); align-items: center; gap: 10px; padding: 10px 6px 10px 0; }
li + li { border-top: 1px solid var(--line); }
li:first-child { padding-top: 2px; }
strong {
  text-align: center; color: var(--panel-accent, var(--blue)); font-weight: 600; font-size: 15px;
  background: var(--surface); background: color-mix(in srgb, currentColor 12%, var(--panel)); border-radius: 6px; padding: 5px 0;
}
li div div { display: flex; justify-content: space-between; gap: 10px; align-items: baseline; overflow-wrap: anywhere; }
time, span { color: var(--muted); font-size: 15px; }
time, em { white-space: nowrap; }
em { font-size: 15px; font-style: normal; color: var(--amber); }
b { font-weight: 550; }
div + div b { color: var(--teal); }
</style>
