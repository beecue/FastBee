<script setup lang="ts">
import { useServices } from '../../core/services';
import type { Settings } from './screen';
defineProps<{ settings: Settings }>();
defineEmits<{ toggle: [key: keyof Settings]; close: [] }>();
const { t } = useServices();
const choices = ['isScale', 'ssyjSwiper', 'sbtxSwiper'] as const;
</script>

<template>
  <aside :aria-label="t('screen.settings')">
    <div><strong>{{ t('screen.settings') }}</strong><button type="button" @click="$emit('close')">{{ t('app.close') }}</button></div>
    <button v-for="key in choices" :key="key" type="button" role="switch" :data-setting="key"
            :aria-checked="settings[key]" @click="$emit('toggle', key)">
      {{ t('screen.' + key) }}<span aria-hidden="true" />
    </button>
  </aside>
</template>

<style scoped>
aside { position: absolute; right: 24px; top: 80px; padding: 20px; border-radius: 12px; background: var(--panel); width: 414px; border: 1px solid var(--line); box-shadow: 0 12px 36px #0008; }
div, aside > button { display: flex; justify-content: space-between; align-items: center; width: 100%; }
aside > button { margin-top: 12px; }
span { background: #50607a; width: 42px; border-radius: 14px; padding: 3px; }
span::before { content: ''; display: block; background: white; width: 16px; height: 16px; border-radius: 50%; }
[aria-checked=true] span { background: #3869df; }
[aria-checked=true] span::before { margin-left: auto; }
</style>
