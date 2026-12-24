<script setup lang="ts">
import { computed, ref } from 'vue';
import {
  ArrowDown, ArrowUp, Connection, Cpu, FolderOpened, Grid, Link, List, Location,
  Monitor, OfficeBuilding, Refresh, RefreshLeft, Search, SetUp, Timer,
} from '@element-plus/icons-vue';
import { allowedRoute } from '../../core/navigation';
import type { AdminList } from '../../core/admin';
import { at, text, type Entity } from '../../types/admin';
import Pagination from '../../components/Pagination.vue';
import ImagePreview from '../../components/ImagePreview.vue';

const props = defineProps<{ model: AdminList; groups?: Entity[] }>();
const view = defineModel<string>('view', { required: true });
const { definition, state, s: { t } } = props.model;
const product = definition.pk === 'productId';
const showFilters = ref(true);
const modes = [
  { value: 'cards', icon: Grid, label: 'catalogUi.cards' },
  { value: 'table', icon: List, label: 'catalogUi.table' },
];
const relatedPath = product ? '/iot/category' : '/iot/group';
const relatedPage = computed(() => {
  const { router, user } = props.model.s;
  if (!user.token || user.needChangePwd || !props.model.permitted(product ? 'iot:category:list' : 'iot:group:list')) return false;
  return router.getRoutes().some(route => route.path === relatedPath)
    && allowedRoute(router.resolve(relatedPath), user.roles, user.permissions);
});
const columns = ref(definition.columns.filter(column => !column.hidden).map(column => column.key));
const shownColumns = computed(() => definition.columns.filter(column => columns.value.includes(column.key)));
const fields = definition.filters.filter(field => !field.kind || field.kind === 'text');
const productStatuses = computed(() => [
  { label: t('catalogUi.all'), value: undefined },
  ...[2, 1].map(value => ({
    label: lookup('iot_product_status', value) || t(value === 2 ? 'catalogUi.published' : 'catalogUi.unpublished'),
    value,
  })),
]);

function lookup(dict: string, value: unknown) {
  return state.dictionaries[dict]?.find(item => item.dictValue === text(value))?.dictLabel;
}
function display(value: unknown, dict?: string) {
  return (dict && lookup(dict, value)) || text(value) || '—';
}
function status(row: Entity) {
  if (product) return productStatuses.value.find(item => item.value === Number(row.status))?.label || display(row.status, 'iot_product_status');
  return lookup('iot_device_status', row.status)
    || ([1, 2, 3, 4].includes(Number(row.status)) ? t('iot.deviceStatus.' + row.status) : display(row.status));
}
function selectStatus(value?: number) {
  state.query.status = value;
  props.model.search();
}
function groupId(value: unknown) {
  return typeof value === 'number' ? value : text(value);
}
</script>

<template>
  <div class="iot-catalog page-grid">
    <header class="page-heading">
      <div>
        <h1>{{ t(definition.title) }}</h1>
        <p>{{ t(product ? 'catalogUi.productHint' : 'catalogUi.deviceHint') }}</p>
      </div>
    </header>
    <div class="filter-panel">
      <div v-show="showFilters" class="filter-row">
        <el-form class="filter-fields" @submit.prevent>
          <el-form-item v-for="field in fields" :key="field.key" :label="t(field.label)">
            <el-input :model-value="text(state.query[field.key])" clearable
              :prefix-icon="field.key === 'categoryName' ? FolderOpened : Search"
              :aria-label="t(field.label)" :placeholder="t('catalogUi.' + field.key)"
              @update:model-value="state.query[field.key] = $event" />
          </el-form-item>
          <div v-if="product" role="group" :aria-label="t('fields.status')" class="segments publish-filter">
            <button v-for="item in productStatuses" :key="item.value ?? 'all'" type="button"
              :aria-pressed="item.value === state.query.status" @click="selectStatus(item.value)">{{ item.label }}</button>
          </div>
          <template v-else>
            <el-form-item :label="t('fields.status')" class="device-option">
              <el-select :model-value="state.query.status == null ? undefined : Number(state.query.status)" clearable
                :placeholder="t('fields.status')" @update:model-value="state.query.status = $event">
                <el-option v-for="item in state.dictionaries.iot_device_status" :key="item.dictValue"
                  :label="item.dictLabel" :value="Number(item.dictValue)" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('iot.field.groupName')" class="device-option">
              <el-select :model-value="groupId(state.query.groupId)" filterable clearable
                :placeholder="t('iot.field.groupName')" @update:model-value="state.query.groupId = $event">
                <el-option v-for="item in groups" :key="text(item.id)" :label="text(item.label)"
                  :value="groupId(item.id)" :disabled="item.status === '1'" />
              </el-select>
            </el-form-item>
          </template>
          <div class="query-actions">
            <el-button :icon="Search" type="primary" plain native-type="submit" @click="model.search">{{ t('admin.search') }}</el-button>
            <el-button :icon="RefreshLeft" text @click="model.reset">{{ t('admin.reset') }}</el-button>
          </div>
        </el-form>
      </div>
      <div class="admin-toolbar">
        <div class="action-group">
          <slot name="toolbar" />
          <el-button v-if="relatedPage" :icon="FolderOpened" @click="model.s.router.push(relatedPath)">
            {{ t(product ? 'iot.title.category' : 'iot.title.group') }}
          </el-button>
        </div>
        <div class="view-controls">
          <el-popover v-if="view === 'table'" trigger="click" placement="bottom-end">
            <template #reference>
              <el-button circle :icon="SetUp" :title="t('admin.columnSettings')" :aria-label="t('admin.columnSettings')" />
            </template>
            <el-checkbox-group v-model="columns" :min="1">
              <el-checkbox v-for="column in definition.columns" :key="column.key" :value="column.key">{{ t(column.label) }}</el-checkbox>
            </el-checkbox-group>
          </el-popover>
          <div class="segments view-switch" role="group" :aria-label="t('iot.changeView')">
            <button v-for="mode in modes" :key="mode.value" type="button" :aria-pressed="mode.value === view" @click="view = mode.value">
              <el-icon><component :is="mode.icon" /></el-icon>
              <span v-if="view !== mode.value" class="sr-only">{{ t('iot.changeView') }}</span>
              <span v-text="t(mode.label)" />
            </button>
          </div>
          <el-button circle :icon="showFilters ? ArrowUp : ArrowDown" :aria-expanded="showFilters"
            :title="t(showFilters ? 'catalogUi.hide' : 'catalogUi.show')" :aria-label="t(showFilters ? 'catalogUi.hide' : 'catalogUi.show')"
            @click="showFilters = !showFilters" />
          <el-button circle :icon="Refresh" :title="t('app.refresh')" @click="model.load">
            <span class="sr-only">{{ t('app.refresh') }}</span>
          </el-button>
        </div>
      </div>
    </div>

    <el-alert v-if="state.error" :title="state.error" type="error" :closable="false" show-icon />
    <div v-loading="state.loading" class="catalog-results" :aria-busy="state.loading">
      <div v-if="view === 'cards'" class="catalog-cards">
        <article v-for="row in state.rows" :key="text(row[definition.pk])" class="catalog-card">
          <header>
            <div class="product-icon">
              <ImagePreview v-if="product && row.imgUrl" :value="row.imgUrl" />
              <el-icon v-else><component :is="product ? Cpu : Monitor" /></el-icon>
            </div>
            <div class="item-title">
              <h3 :title="text(row[product ? 'productName' : 'deviceName'])">{{ display(row[product ? 'productName' : 'deviceName']) }}</h3>
              <span :title="text(row.serialNumber)">{{ product ? 'P-' + text(row.productId) : display(row.serialNumber) }}</span>
            </div>
            <div class="item-badges">
              <span class="item-state" :class="{ good: Number(row.status) === (product ? 2 : 3), pending: Number(row.status) === 1 }">{{ status(row) }}</span>
              <span v-if="product && row.transport" :title="text(row.transport)"><el-icon><Link /></el-icon>{{ row.transport }}</span>
            </div>
          </header>
          <div v-if="product" class="item-fields">
            <div>
              <span><el-icon><Cpu /></el-icon>{{ display(row.deviceType, 'iot_device_type') }}</span>
              <span><el-icon><Link /></el-icon>{{ display(row.networkMethod, 'iot_network_method') }}</span>
            </div>
            <div>
              <span><el-icon><FolderOpened /></el-icon>{{ t('catalogUi.category') }}</span>
              <b :title="text(row.categoryName)">{{ display(row.categoryName) }}</b>
            </div>
            <div>
              <span><el-icon><OfficeBuilding /></el-icon>{{ t('catalogUi.organization') }}</span>
              <b :title="text(row.tenantName)">{{ display(row.tenantName) }}</b>
            </div>
          </div>
          <div v-else class="item-fields">
            <div>
              <span><el-icon><Connection /></el-icon>{{ t('iot.field.productName') }}</span>
              <b :title="text(row.productName)">{{ display(row.productName) }}</b>
            </div>
            <div>
              <span><el-icon><Location /></el-icon>{{ t('iot.field.networkAddress') }}</span>
              <b :title="text(row.networkAddress)">{{ display(row.networkAddress) }}</b>
            </div>
            <div>
              <span><el-icon><Timer /></el-icon>{{ t('iot.field.activeTime') }}</span>
              <b>{{ display(row.activeTime) }}</b>
            </div>
          </div>
          <footer class="item-actions"><slot name="actions" :row="row" /></footer>
        </article>
        <el-empty v-if="!state.loading && !state.rows.length && !state.error" :description="t('app.empty')" />
      </div>
      <el-table v-else :data="state.rows" :row-key="definition.pk" @sort-change="model.sort">
        <el-table-column v-for="column in shownColumns" :key="column.key" :prop="column.key" :label="t(column.label)"
          :width="column.width" :sortable="column.sortable ? 'custom' : false" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <ImagePreview v-if="column.kind === 'image'" :value="at(row, column.key)" />
            <template v-else>{{ display(at(row, column.key), column.dict) }}</template>
          </template>
        </el-table-column>
        <el-table-column :label="t('app.actions')" min-width="224" fixed="right">
          <template #default="{ row }"><div class="item-actions"><slot name="actions" :row="row" /></div></template>
        </el-table-column>
      </el-table>
    </div>
    <div class="catalog-pages">
      <Pagination :total="state.total" v-model:page="state.query.pageNum" v-model:limit="state.query.pageSize" @pagination="model.load" />
    </div>
  </div>
</template>

<style scoped>
.iot-catalog {
  --tint: color-mix(in srgb, var(--fb-accent) 3%, var(--fb-surface));
  --line: 1px solid var(--fb-border);
  color: var(--fb-text);
  font-size: 12px;
}
.catalog-card {
  overflow: hidden;
  border: var(--line);
  border-radius: 10px;
  background: var(--fb-surface);
}
.filter-panel { overflow: hidden; }
.filter-row .filter-fields :deep(.el-form-item) { flex-basis: 210px; }
.filter-row .filter-fields :deep(.device-option) { flex-basis: 156px; }
.sr-only {
  position: absolute;
  overflow: hidden;
  width: 1px;
  height: 1px;
  clip-path: inset(50%);
  white-space: nowrap;
}
.view-controls {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-left: auto;
}
.view-controls :deep(.el-button) {
  height: 32px;
  width: 32px;
  min-width: 32px;
  padding: 0;
  color: var(--fb-accent);
  background: transparent;
}
.view-controls :deep(.el-button > span) { margin-left: 0; }
.view-controls :deep(.el-icon) { font-size: 14px; }
.segments {
  display: inline-flex;
  padding: 3px;
  gap: 2px;
  min-height: 32px;
  border: none;
  border-radius: 8px;
  background: var(--fb-bg);
  color: var(--fb-muted);
  font: inherit;
}
.segments button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 0 12px;
  gap: 6px;
  border: none;
  border-radius: 5px;
  font: inherit;
  background: transparent;
  color: inherit;
  cursor: pointer;
}
.segments button:hover { color: var(--fb-accent); }
.segments button[aria-pressed="true"] {
  color: var(--fb-accent);
  background: var(--fb-surface);
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--fb-accent) 14%, transparent);
}
.view-switch { border: var(--line); }
.view-switch button { padding: 0 7px; }
.catalog-results { min-height: 80px; }
.catalog-cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 340px), 1fr));
  gap: 12px;
}
.catalog-cards :deep(.el-empty) { grid-column: 1 / -1; }
.catalog-card { transition: border-color .18s, box-shadow .18s; }
.catalog-card:hover, .catalog-card:focus-within {
  border-color: color-mix(in srgb, var(--fb-accent) 48%, var(--fb-border));
  box-shadow: 0 4px 12px rgb(25 53 99 / 6%);
}
.catalog-card > header {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 66px;
  padding: 8px 12px;
  background: var(--tint);
}
.product-icon {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  flex-shrink: 0;
  border-radius: 7px;
  color: var(--fb-accent);
  font-size: 21px;
  background: var(--fb-surface);
  overflow: hidden;
}
.product-icon :deep(.el-image) { max-width: 30px; max-height: 30px; }
.item-title { flex: 1; min-width: 0; }
.item-title h3, .item-title span, .item-fields b, .item-badges span {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.item-title h3 { margin: 0 0 4px; font-weight: 600; font-size: 14px; line-height: 20px; }
.item-title span { color: var(--fb-muted); line-height: 17px; }
.item-badges { display: grid; grid-template-columns: minmax(0, 1fr); justify-items: end; gap: 4px; max-width: 42%; min-width: 0; }
.item-badges span {
  max-width: 100%;
  padding: 0 9px;
  border-radius: 12px;
  font-size: 11px;
  line-height: 22px;
  color: var(--fb-accent);
  background: color-mix(in srgb, currentColor 8%, var(--fb-surface));
}
.item-badges .el-icon { vertical-align: -2px; margin-right: 5px; font-size: 13px; }
.item-badges .item-state { color: var(--fb-muted); }
.item-badges .item-state::before {
  display: inline-block;
  width: 5px;
  height: 5px;
  margin-right: 5px;
  border-radius: 50%;
  vertical-align: 2px;
  background: currentColor;
  content: "";
}
.item-badges .good { color: color-mix(in srgb, #08aa76 75%, var(--fb-text)); }
.item-badges .pending { color: color-mix(in srgb, #ec9405 76%, var(--fb-text)); }
.item-fields { display: grid; padding: 6px 12px; gap: 2px; color: var(--fb-muted); }
.item-fields > div, .item-fields span, .item-actions {
  display: flex;
  align-items: center;
}
.item-fields > div { display: grid; grid-template-columns: minmax(106px, 35%) minmax(0, 1fr); gap: 8px; min-height: 24px; }
.item-fields span { min-width: 0; overflow-wrap: anywhere; }
.item-fields span { gap: 6px; }
.item-fields .el-icon { font-size: 14px; }
.item-fields b { text-align: left; color: var(--fb-text); font-weight: 400; }
.catalog-card .item-actions {
  border-top: var(--line);
  background: var(--tint);
  min-height: 34px;
}
.item-actions > :deep(.el-button) {
  flex: 1;
  margin: 0;
  min-height: 30px;
  font-size: 12px;
  padding: 0 4px;
}
.item-actions :deep(.el-icon) { font-size: 15px; }
.item-actions :deep(.el-dropdown) { position: relative; }
.item-actions :deep(.el-dropdown::before) {
  content: "";
  position: absolute;
  inset: 8px auto 8px 0;
  border-left: var(--line);
}
.item-actions :deep(.el-dropdown .el-button) { min-width: 42px; height: 32px; }
.catalog-results :deep(.el-table) { border: var(--line); border-radius: 10px; }
.catalog-pages { overflow-x: auto; }
.catalog-pages :deep(.el-pagination) { margin-top: 0; }
@media (max-width: 760px) {
  .filter-row .filter-fields :deep(.el-form-item) { flex: 1 1 145px; }
  .filter-row .publish-filter { flex: 1 0 auto; }
  .publish-filter button { flex: 1; padding: 0 5px; }
  .admin-toolbar, .view-controls { gap: 5px; }
  .view-switch button { padding: 0 4px; gap: 3px; }
  .catalog-cards { grid-template-columns: 1fr; }
  .catalog-results :deep(.el-table-fixed-column--right) { position: static !important; }
}
</style>
