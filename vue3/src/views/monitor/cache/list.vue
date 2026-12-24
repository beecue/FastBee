<script setup lang="ts">
import { Coin, Delete, Document, Key, Refresh } from '@element-plus/icons-vue';
import { onMounted,onBeforeUnmount,ref } from 'vue';
import { useServices } from '../../../core/services';
import { createMonitorCacheApi } from '../../../api/admin/monitor/cache';
import { hasAnyPermission } from '../../../utils/security';
import { entities,entity,text,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
const s = useServices(), api = createMonitorCacheApi(s.http);
const names = ref<Entity[]>([]), keys = ref<string[]>([]), value = ref<Entity>({});
const current = ref(''), selected = ref(''), error = ref('');
const loading = ref(false), reading = ref(false);
let active = true, version = 0;

function allowed() {
  return hasAnyPermission(s.user.permissions, ['monitor:cache:list']);
}
async function loadNames() {
  if (!allowed()) { error.value = s.t('request.forbidden'); return; }
  loading.value = true;
  error.value = '';
  try {
    const result = await api.listCacheName();
    if (active) names.value = entities(result.data);
  } catch (cause) { error.value = errorText(cause); }
  finally { loading.value = false; }
}
async function loadKeys(row?: Entity) {
  const name = row ? text(row.cacheName) : current.value;
  if (!allowed() || !name) return;
  const ticket = ++version;
  reading.value = true;
  error.value = '';
  try {
    const result = await api.listCacheKey(name);
    if (active && ticket === version) {
      current.value = name;
      keys.value = Array.isArray(result.data) ? result.data.map(text) : [];
      selected.value = '';
      value.value = {};
    }
  } catch (cause) { if (active && ticket === version) error.value = errorText(cause); }
  finally { if (ticket === version) reading.value = false; }
}
async function detail(key: string) {
  if (!allowed() || reading.value) return;
  const ticket = ++version, name = current.value;
  error.value = '';
  try {
    const result = await api.getCacheValue(name, key);
    if (active && ticket === version && current.value === name) {
      value.value = entity(result.data);
      selected.value = key;
    }
  } catch (cause) { if (active && ticket === version) error.value = errorText(cause); }
}
async function clear(kind: 'name' | 'key' | 'all', key?: string) {
  if (!allowed() || !await s.confirm(s.t('admin.confirmAction'))) return;
  try {
    await (kind === 'all' ? api.clearCacheAll() : kind === 'key' ? api.clearCacheKey(key ?? '') : api.clearCacheName(key ?? ''));
    value.value = {};
    selected.value = '';
    await loadNames();
    await loadKeys();
    s.ui.success(s.t('admin.saved'));
  } catch (cause) { error.value = errorText(cause); }
}
onMounted(loadNames);
onBeforeUnmount(() => { active = false; version++; });
</script>

<template>
  <div class="page-grid">
    <div class="page-heading">
      <div>
        <h1>{{ s.t('admin.cacheList') }}</h1>
        <p>{{ s.t('toolsUi.listHint') }}</p>
      </div>
      <div class="toolbar">
        <el-button :icon="Refresh" :loading="loading" @click="loadNames">{{ s.t('app.refresh') }}</el-button>
        <el-button :icon="Delete" type="danger" plain :disabled="!allowed()" @click="clear('all')">
          {{ s.t('admin.cleanAll') }}
        </el-button>
      </div>
    </div>
    <el-alert v-if="error" :title="error" type="error" @close="error = ''" />
    <div class="cache-workspace">
      <section class="page-card cache-names">
        <header>
          <h2><el-icon><Coin /></el-icon>{{ s.t('fields.cacheName') }}</h2>
          <span class="count">{{ names.length }}</span>
        </header>
        <el-table v-loading="loading" :data="names" row-key="cacheName" highlight-current-row
          :current-row-key="current" @row-click="loadKeys">
          <el-table-column prop="cacheName" :label="s.t('fields.cacheName')" min-width="130">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="loadKeys(row)">{{ row.cacheName }}</el-button>
            </template>
          </el-table-column>
          <el-table-column prop="remark" :label="s.t('fields.remark')" min-width="112" />
          <el-table-column :label="s.t('app.actions')" width="80" align="center">
            <template #default="{ row }">
              <el-button link type="danger" @click.stop="clear('name', row.cacheName)">{{ s.t('admin.clean') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
      </section>
      <section v-loading="reading" class="page-card">
        <header>
          <h2><el-icon><Key /></el-icon>{{ s.t('fields.cacheKey') }}</h2>
          <span v-if="current" class="count">{{ keys.length }}</span>
          <el-button :icon="Refresh" :disabled="!current" class="reload" circle :title="s.t('app.refresh')"
            :aria-label="s.t('app.refresh')" @click="loadKeys()" />
        </header>
        <p v-if="current" class="current">{{ current }}</p>
        <ul v-if="keys.length" class="cache-keys">
          <li v-for="key in keys" :key="key" :class="{ selected: key === selected }">
            <button type="button" :aria-pressed="key === selected" @click="detail(key)">{{ key.replace(current, '') || key }}</button>
            <el-button link type="danger" @click="clear('key', key)">{{ s.t('admin.clean') }}</el-button>
          </li>
        </ul>
        <el-empty v-else :image-size="86" :description="s.t(current ? 'app.empty' : 'toolsUi.selectGroup')" />
      </section>
      <section class="page-card cache-value">
        <header><h2><el-icon><Document /></el-icon>{{ s.t('fields.cacheValue') }}</h2></header>
        <dl v-if="selected">
          <dt>{{ s.t('fields.cacheName') }}</dt>
          <dd>{{ text(value.cacheName) }}</dd>
          <dt>{{ s.t('fields.cacheKey') }}</dt>
          <dd>{{ text(value.cacheKey) }}</dd>
          <dt>{{ s.t('fields.cacheValue') }}</dt>
          <dd><pre>{{ text(value.cacheValue) }}</pre></dd>
        </dl>
        <el-empty v-else :image-size="86" :description="s.t('toolsUi.selectKey')" />
      </section>
    </div>
  </div>
</template>

<style scoped>
.cache-workspace { display: grid; grid-template-columns: 1.2fr 1fr 1.1fr; gap: 12px; }
header, h2 { display: flex; align-items: center; gap: 8px; }
header { min-height: 32px; margin-bottom: 12px; }
h2 { margin: 0; }
h2 .el-icon { color: var(--fb-accent); }
.count { font-size: 12px; padding: 2px 8px; border-radius: 12px; background: var(--fb-panel); color: var(--fb-muted); }
.reload { margin-left: auto; }
.cache-names :deep(.el-table__row) { cursor: pointer; }
.cache-names :deep(.el-button.is-link) { max-width: 100%; white-space: normal; line-height: 20px; text-align: left; }
.current { background: var(--fb-panel); color: var(--fb-muted); margin: 0; padding: 9px; font-size: 13px; border-radius: 6px; }
.cache-keys { padding: 0; list-style: none; max-height: max(320px, calc(100vh - 300px)); overflow: auto; margin: 4px 0; }
.cache-keys li { display: flex; align-items: center; gap: 8px; padding: 0 8px; border-bottom: 1px solid var(--fb-border); }
.cache-keys li:hover { background: var(--fb-panel); }
.cache-keys li.selected { background: var(--el-color-primary-light-9); color: var(--fb-accent); }
.cache-keys button:not(.el-button) {
  flex: 1;
  min-width: 0;
  min-height: 42px;
  padding: 8px 0;
  text-align: left;
  border: none;
  background: none;
  color: inherit;
  font-size: 13px;
  line-height: 20px;
  overflow-wrap: anywhere;
  cursor: pointer;
}
dl, pre { margin: 0; }
dt { color: var(--fb-muted); font-size: 13px; }
dd { margin: 4px 0 16px; line-height: 22px; }
pre {
  max-height: max(220px, calc(100vh - 444px));
  overflow: auto;
  padding: 12px;
  border-radius: 6px;
  background: var(--fb-panel);
  border: 1px solid var(--fb-border);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font-size: 13px;
}
@media (max-width: 1220px) {
  .cache-workspace { grid-template-columns: 1.2fr 1fr; }
  .cache-value { grid-column: 1 / -1; }
}
@media (max-width: 768px) {
  .cache-workspace { grid-template-columns: minmax(0, 1fr); }
}
</style>
