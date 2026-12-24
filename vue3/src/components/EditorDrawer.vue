<script setup lang="ts">
import { computed } from 'vue';

const props = withDefaults(defineProps<{
  modelValue: boolean;
  title: string;
  description?: string;
  size?: number;
  busy?: boolean;
  closeOnClickModal?: boolean;
}>(), { size: 640, closeOnClickModal: true });
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>();
const width = computed(() => 'min(' + props.size + 'px, calc(100vw - 24px))');
</script>

<template>
  <el-drawer class="editor-drawer" :model-value="modelValue" :title="title" :size="width"
    append-to-body destroy-on-close direction="rtl" :show-close="!busy"
    :close-on-click-modal="closeOnClickModal && !busy" :close-on-press-escape="!busy"
    @update:model-value="emit('update:modelValue', $event)">
    <template #header="{ titleId }">
      <div class="editor-heading">
        <h2 :id="titleId">{{ title }}</h2>
        <p v-if="description">{{ description }}</p>
      </div>
    </template>
    <div class="console-editor-form" :aria-busy="busy">
      <slot />
    </div>
    <template v-if="$slots.footer" #footer><slot name="footer" /></template>
  </el-drawer>
</template>
