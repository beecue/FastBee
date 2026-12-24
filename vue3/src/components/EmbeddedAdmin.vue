<script setup lang="ts">
import {computed} from 'vue';
import {hasAnyPermission} from '../utils/security';
import {useServices} from '../core/services';
import { TopRight } from '@element-plus/icons-vue';
import IFrame from './iFrame/index.vue';
const props=defineProps<{path:string;title:string;permission:string}>(),s=useServices();
const allowed=computed(()=>!!s.user.token&&s.user.ready&&!s.user.needChangePwd&&hasAnyPermission(s.user.permissions,[props.permission]));
const target=computed(()=>s.http.baseURL.replace(/\/$/,'')+props.path);
const summary = computed(() => props.title === 'admin.swagger' ? 'profileUi.swagger'
  : props.title === 'admin.druid' ? 'profileUi.druid' : undefined);
</script>
<template>
  <div class="page-grid embedded-admin">
    <header class="page-heading">
      <div>
        <h1>{{ s.t(title) }}</h1>
        <p v-if="summary">{{ s.t(summary) }}</p>
      </div>
      <a v-if="allowed" :href="target" target="_blank" rel="noopener noreferrer">
        {{ s.t('error.openExternal') }}<TopRight aria-hidden="true" />
      </a>
    </header>
    <section class="page-card frame-panel">
      <el-result v-if="!allowed" icon="warning" :title="s.t('request.forbidden')" />
      <IFrame v-if="allowed" :key="s.user.epoch" :src="target" :title="s.t(title)"
              height="calc(100dvh - 190px - var(--tags-height, 0px))" referrerpolicy="same-origin" />
    </section>
  </div>
</template>

<style scoped>
.embedded-admin .page-card.frame-panel { padding:0; overflow:hidden; min-height:320px }
.embedded-admin a {
  display:inline-flex;
  align-items:center;
  gap:6px;
  padding:6px 12px;
  border:1px solid var(--el-color-primary-light-8);
  border-radius:6px;
  background:var(--el-color-primary-light-9);
  color:var(--fb-accent);
  font-size:13px;
  line-height:20px;
}
.embedded-admin a:hover { border-color:var(--fb-accent) }
.embedded-admin svg { width:15px; height:15px }
</style>
