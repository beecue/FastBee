<script setup lang="ts">
import { computed } from 'vue';
import type { Entity } from '../../../types/admin';
import { useServices } from '../../../core/services';
import { count, metricFields } from '../screen';
const props = defineProps<{ row: Entity }>();
const { t } = useServices();
const values = computed(() => metricFields.map(key => ({ key, value: count(props.row[key]) })));
const peak = computed(() => Math.max(1, ...values.value.map(item => item.value ?? 0)));
</script>
<template>
  <dl>
    <div v-for="item in values" :key="item.key">
      <dt>{{ t('screen.' + item.key) }}</dt>
      <span aria-hidden="true"><i :style="{ width: (item.value ?? 0) / peak * 100 + '%' }" /></span>
      <dd>{{ item.value ?? '—' }}</dd>
    </div>
  </dl>
</template>
<style scoped>
dl { margin: 0; display: grid; height: 100%; }
div { display: grid; align-items: center; grid-template-columns: 160px 1fr 110px; font-size: 16px; gap: 12px; }
dt { color: #c6d4ed; }
dd { text-align: right; margin: 0; font-weight: 600; overflow: auto; }
span, i { display: block; height: 6px; border-radius: 4px; background: var(--track); }
i { background: var(--blue); }
div:nth-child(-n+2) i { background: var(--teal); }
</style>
