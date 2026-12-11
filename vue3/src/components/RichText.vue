<script setup lang="ts">
import { computed } from 'vue';
import { sanitizeRichText } from '../utils/sanitize';
const props = defineProps<{ content: string }>();
const safe = computed(() => sanitizeRichText(props.content));
</script>
<template><div class="rich-text" v-html="safe" /></template>
