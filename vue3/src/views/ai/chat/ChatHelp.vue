<script setup lang="ts">
import { QuestionFilled } from '@element-plus/icons-vue';
import { useServices } from '../../../core/services';
defineProps<{ compact?: boolean }>();
const { t } = useServices();
</script>

<template>
  <el-popover trigger="click" placement="bottom" :width="270" :title="t('copilot.help')">
    <template #reference>
      <button type="button" class="help" :aria-label="t('copilot.help')" :title="t('copilot.help')">
        <el-icon><QuestionFilled /></el-icon><span v-if="!compact">{{ t('copilot.help') }}</span>
      </button>
    </template>
    <div>{{ t('ai.intro') }}</div>
    <p>{{ t('copilot.tip') }}</p>
    <div>{{ t('ai.caution') }}</div>
  </el-popover>
</template>

<style scoped>
.help {
  display:inline-flex; align-items:center; gap:6px; color:var(--fb-ink); background:none; border:none;
  min-width:28px; justify-content:center; font-size:12px; height:30px; padding:0 4px; cursor:pointer;
}
.help:hover { color:var(--fb-accent) }
</style>
