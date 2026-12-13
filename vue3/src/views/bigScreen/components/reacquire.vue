<script setup lang="ts">
import { useServices } from '../../../core/services';
withDefaults(defineProps<{ lineHeight?: string }>(), { lineHeight: '200px' });
defineEmits<{ onclick: [event: MouseEvent] }>();
const { t } = useServices();
</script>
<template>
  <button type="button" :style="{ lineHeight }" @click="$emit('onclick', $event)"><slot>{{ t('app.retry') }}</slot></button>
</template>
