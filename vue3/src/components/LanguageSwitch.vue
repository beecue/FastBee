<script setup lang="ts">
import { useServices } from '../core/services';
const s = useServices();
</script>
<template><el-select :model-value="s.preferences.language" class="language-select" :aria-label="s.t('app.language')" @change="s.setLanguage">
<el-option label="简体中文" value="zh-CN" /><el-option label="English" value="en-US" />
</el-select>
<el-button v-if="s.languageSyncFailed.value" link type="warning" :title="s.languageFeedback.value?.message"
  @click="s.setLanguage(s.preferences.language)">{{ s.t('app.retry') }}</el-button>
</template>
