<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../../../core/services';
import type { Reading } from '../screen';
import Reacquire from './reacquire.vue';
const props = withDefaults(defineProps<{ title?: string; note?: string; reading?: Reading; paused?: boolean }>(), { title: '' });
const { t } = useServices();
const status = computed(() => props.reading?.status);
const retained = computed(() => status.value === 'loading' && props.reading?.data !== undefined);
</script>
<template>
  <section :aria-label="title" :aria-busy="status === 'loading'">
    <header v-if="title">
      <h2>{{ title }}</h2>
      <span v-if="reading?.updated">{{ t('screen.updated') }} {{ reading.updated }}</span>
      <small v-if="note">{{ note }}</small>
      <span v-if="paused" class="paused">{{ t('screen.paused') }}</span>
      <span v-else-if="retained">{{ t('app.loading') }}</span>
    </header>
    <div class="content">
      <slot v-if="!reading || status === 'success' || retained" />
      <div v-else class="empty" role="status">
        <span v-if="status === 'error'" class="error">{{ t('app.error') }}</span>
        <span v-else-if="status === 'forbidden'">{{ t('app.forbidden') }}</span>
        <span v-else-if="status === 'empty'">{{ t('app.empty') }}</span>
        <span v-else>{{ t(paused ? 'screen.paused' : 'app.loading') }}</span>
        <Reacquire v-if="!paused && (status === 'empty' || status === 'error')" line-height="24px" @onclick="reading.refresh" />
      </div>
    </div>
  </section>
</template>
<style scoped>
section { border: 1px solid var(--line); border-radius: 14px; background: var(--panel); padding: 16px 20px; display: flex; flex-direction: column; min-width: 0; min-height: 0; gap: 10px; }
header { display: grid; grid-template-columns: 1fr auto; align-items: center; color: var(--muted); font-size: 14px; row-gap: 3px; }
h2 { font-size: 21px; font-weight: 600; margin: 0; color: var(--light); }
small { grid-column: 1; font-size: 15px; }
header span { text-align: right; }
.paused { color: var(--amber); }
.error { color: var(--red); }
.content { flex: 1; min-height: 0; }
.empty { display: flex; align-items: center; justify-content: center; gap: 18px; flex-direction: column; height: 100%; color: var(--muted); }
</style>
