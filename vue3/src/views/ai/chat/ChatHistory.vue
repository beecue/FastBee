<script setup lang="ts">
import { computed } from 'vue';
import { MoreFilled } from '@element-plus/icons-vue';
import type { Session } from '../../../api/ai';
import { useServices } from '../../../core/services';

const props = defineProps<{
  rows: Session[]; session?: string; loading: boolean; failed: boolean; total: number;
}>();
const emit = defineEmits<{ select: [id: string]; more: []; retry: [] }>();
const { t } = useServices();

function day(date: Date) {
  return Date.UTC(date.getFullYear(), date.getMonth(), date.getDate()) / 86400000;
}
const groups = computed(() => {
  const today = day(new Date());
  const buckets = ['copilot.today', 'copilot.week', 'copilot.month', 'copilot.earlier']
    .map(label => ({ label, rows: [] as Session[] }));
  for (const row of props.rows) {
    const age = today - day(new Date(row.lastMessageAt));
    buckets[age <= 0 ? 0 : age < 7 ? 1 : age < 30 ? 2 : 3]!.rows.push(row);
  }
  return buckets.filter(group => group.rows.length);
});
function scrolled(event: Event) {
  const el = event.currentTarget as HTMLElement;
  if (!props.loading && !props.failed && props.rows.length < props.total
    && el.scrollTop + el.clientHeight >= el.scrollHeight - 40) emit('more');
}
</script>

<template>
  <nav :aria-label="t('ai.recent')" :aria-busy="loading" @scroll="scrolled">
    <template v-for="group in groups" :key="group.label">
      <small>{{ t(group.label) }}</small>
      <div v-for="row in group.rows" :key="row.sessionId" class="history-row"
        :class="{ selected: session === row.sessionId }">
        <button type="button" :aria-current="session === row.sessionId" :title="row.title"
          @click="emit('select', row.sessionId)">{{ row.title || t('ai.session') }}</button>
        <el-popover trigger="click" placement="bottom-end" :width="224">
          <template #reference>
            <button type="button" class="details" :aria-label="t('ai.details') + ' ' + row.title" :title="t('ai.details')">
              <el-icon><MoreFilled /></el-icon>
            </button>
          </template>
          <strong class="session-title">{{ row.title || t('ai.session') }}</strong>
          <div>{{ t('ai.state') }} · {{ t('ai.status.' + row.status) }}</div>
          <div>{{ t('ai.turns') }} · {{ row.turnNo }}</div>
          <div>{{ t('ai.updated') }} · {{ row.lastMessageAt }}</div>
        </el-popover>
      </div>
    </template>
    <small v-if="failed" role="alert">
      {{ t('app.error') }}
      <el-button link type="primary" @click="emit('retry')">{{ t('app.retry') }}</el-button>
    </small>
    <small v-else-if="!rows.length">{{ t(loading ? 'ai.loading' : 'ai.askFirst') }}</small>
    <el-button v-else-if="rows.length < total" link :loading="loading" @click="emit('more')">{{ t('ai.more') }}</el-button>
  </nav>
</template>

<style scoped>
nav { flex:1; min-height:0; overflow:auto; overscroll-behavior:contain; scrollbar-width:thin; padding-top:4px }
small { display:block; padding:10px; font-size:12px; color:var(--fb-muted); line-height:1.5 }
.history-row { display:flex; align-items:center; border-radius:7px; margin-bottom:3px }
button {
  border:0; background:transparent; cursor:pointer; flex:1; height:40px; padding:0 10px;
  min-width:0; white-space:nowrap; text-overflow:ellipsis; overflow:hidden; text-align:left; color:inherit;
}
button:focus-visible { outline-offset:-2px }
.details { display:grid; place-items:center; flex:0 0 32px; color:var(--fb-muted); padding:0 }
.history-row:hover,.selected { background:var(--el-color-primary-light-9) }
.selected,.details:hover { color:var(--fb-accent) }
.session-title { display:block; overflow-wrap:anywhere; max-height:8em; overflow:auto; margin-bottom:6px }
</style>
