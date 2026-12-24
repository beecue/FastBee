<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue';
import {
  ArrowRight, Bell, Box, Connection, Cpu, DataAnalysis, DataLine,
  Link, Location, Monitor, Odometer, Operation, Refresh, VideoCamera,
} from '@element-plus/icons-vue';
import { useServices } from '../core/services';
import { createDashboard } from '../core/dashboard';
import { resource, loadResource } from '../core/resources';
import { allowedRoute } from '../core/navigation';
import type { DeviceStatistics, DeviceSummary, Notice, DictValue } from '../types';
import { hasAnyPermission } from '../utils/security';
import ResourceState from '../components/ResourceState.vue';
import MetricChart from '../components/MetricChart.vue';
import DeviceMap from '../components/DeviceMap.vue';
import ServerDetails from '../components/ServerDetails.vue';
import RichText from '../components/RichText.vue';
import DictTag from '../components/DictTag.vue';
import mobileQr from '../assets/mobile-qr.jpg';
import RightToolbar from '../components/RightToolbar.vue';

defineOptions({ name: 'Index' });
const s = useServices(), t = s.t, model = createDashboard(s);
const notice = resource<Notice>(), noticeOpen = ref(false);
const filterVisible = ref(false), noticeFilter = ref(''), types = ref<DictValue[]>([]);
const listView = ref(false), serverExpanded = ref(false), refreshed = ref<Date>();
const countFormat = computed(() => new Intl.NumberFormat(s.preferences.language));
const lastRefresh = computed(() => refreshed.value?.toLocaleTimeString(s.preferences.language, { hour12: false }));
const busy = computed(() => [model.statistics, model.devices, model.notices, model.server]
  .some(item => item.status === 'loading'));
const notices = computed(() => model.notices.data?.filter(row => row.noticeTitle.includes(noticeFilter.value)) ?? []);

// 两个接口分别要求查询和列表权限。只从已返回的设备明细汇总状态、类型和产品名称。
const devices = computed(() => model.devices.status === 'success' || model.devices.status === 'empty'
  ? model.devices.data as Array<DeviceSummary & { deviceType?: number | string }> : null);
const stats = computed(() => model.statistics.status === 'success'
  ? model.statistics.data as DeviceStatistics & { propertyCount?: number } : null);
const total = computed(() => stats.value?.deviceCount ?? devices.value?.length);
const deviceGroups = computed(() => {
  const status = new Map<string, number>(), type = new Map<string, number>(), products = new Map<string, number>();
  for (const item of devices.value ?? []) {
    const state = String(item.status), kind = String(item.deviceType);
    status.set(state, (status.get(state) ?? 0) + 1);
    if (item.deviceType != null) type.set(kind, (type.get(kind) ?? 0) + 1);
    const product = item.productName?.trim() || t('app.unknown');
    products.set(product, (products.get(product) ?? 0) + 1);
  }
  return { status, type, products: [...products].sort((a, b) => b[1] - a[1]).slice(0, 4) };
});
const statusKeys = [
  { id: '3', key: 'home.online', color: '#45bda9' },
  { id: '4', key: 'home.offline', color: '#99aecb' },
  { id: '1', key: 'home.inactive', color: '#e3b776' },
  { id: '2', key: 'home.disabled', color: '#e18d8d' },
];
const statusRows = computed(() => statusKeys.map(row => ({
  ...row, value: devices.value ? deviceGroups.value.status.get(row.id) ?? 0
    : row.id === '3' ? stats.value?.deviceOnlineCount : undefined,
})));
const online = computed(() => statusRows.value[0]?.value);
const countBase = computed(() => devices.value?.length ?? total.value);
const rate = computed(() => countBase.value && online.value != null && online.value <= countBase.value
  ? Math.round(online.value / countBase.value * 1000) / 10 : null);
// 类型编号以开源 iot_device_type 字典为准。
const deviceTypes = [
  { id: '1', key: 'overviewUi.direct', icon: Monitor, color: 'var(--accent)' },
  { id: '3', key: 'overviewUi.camera', icon: VideoCamera, color: '#40afa3' },
  { id: '2', key: 'overviewUi.gateway', icon: Connection, color: '#93a9c6' },
];
const typeRows = computed(() => deviceTypes.map(type => {
  const value = devices.value && (!devices.value.length || deviceGroups.value.type.size)
    ? deviceGroups.value.type.get(type.id) ?? 0 : undefined;
  return { ...type, value, width: devices.value?.length && value ? value * 100 / devices.value.length : 0 };
}));
const metrics = [
  { field: 'propertyCount', key: 'overviewUi.properties', icon: DataLine },
  { field: 'monitorCount', key: 'overviewUi.monitor', icon: Monitor },
  { field: 'eventCount', key: 'overviewUi.events', icon: Bell },
  { field: 'functionCount', key: 'overviewUi.functions', icon: Operation },
] as const;
const canOpenDevices = computed(() => {
  const route = s.router.resolve('/iot/device');
  return route.name !== 'NotFound' && hasAnyPermission(s.user.permissions, ['iot:device:list'])
    && allowedRoute(route, s.user.roles, s.user.permissions);
});

function formatCount(value?: number | string) {
  if (typeof value === 'string' && /^\d+$/.test(value)) return countFormat.value.format(BigInt(value));
  return typeof value === 'number' && Number.isFinite(value) ? countFormat.value.format(value) : '—';
}
function number(value: unknown): number {
  const result = typeof value === 'string' ? parseFloat(value.replace(/,/g, '')) : value;
  if (typeof result !== 'number') return Number.NaN;
  return Number.isFinite(result) ? result : Number.NaN;
}
const serverUsage = computed(() => {
  const server = model.server.data;
  return [
    { key: 'home.cpu', value: number(server?.cpu?.used) + number(server?.cpu?.sys), free: number(server?.cpu?.free) },
    { key: 'home.memory', value: number(server?.mem?.used), free: number(server?.mem?.free) },
    { key: 'home.disk', value: number(server?.sysFiles?.[0]?.used), free: number(server?.sysFiles?.[0]?.free) },
  ];
});
const gauges = computed(() => {
  const server = model.server.data;
  // 磁盘容量字符串可能使用不同单位，比例取接口的 usage 字段。
  return [serverUsage.value[0]?.value, server?.mem?.usage, server?.sysFiles?.[0]?.usage].map(value =>
    value != null && Number.isFinite(value) && value >= 0 && value <= 100 ? Math.round(value * 10) / 10 : null);
});
async function detail(value: Notice) {
  noticeOpen.value = true;
  await loadResource(notice, async () => (await s.api.notice(value.noticeId)).data ?? value,
    hasAnyPermission(s.user.permissions, ['system:notice:query']));
}
async function refresh() {
  await model.load();
  if ([model.statistics, model.devices, model.notices, model.server].some(r => r.status === 'success' || r.status === 'empty')) {
    refreshed.value = new Date();
  }
}
async function initialize() {
  await refresh();
  if (hasAnyPermission(s.user.permissions, ['system:notice:list'])) {
    try { types.value = await s.dictionary('sys_notice_type'); }
    catch { types.value = []; }
  }
}
onMounted(initialize);
watch(() => s.preferences.language, () => { if (s.user.ready && !s.user.needChangePwd) void initialize(); });
onBeforeUnmount(model.dispose);
</script>

<template>
  <div class="overview">
    <section class="panel assets">
      <header>
        <h1><el-icon><Cpu /></el-icon>{{ t('overviewUi.assets') }}</h1>
        <div class="total">{{ t('overviewUi.total') }}<strong>{{ formatCount(total) }}</strong>{{ t('overviewUi.unit') }}</div>
      </header>
      <div class="states">
        <div v-for="item in statusRows" :key="item.id" class="line">
          <i class="dot" :style="{ background: item.color }" />{{ t(item.key) }}
          <strong>{{ formatCount(item.value) }}</strong>
        </div>
      </div>
      <div class="segments" aria-hidden="true">
        <i v-for="item in statusRows" :key="item.id"
          :style="{ background: item.color, width: countBase && item.value ? item.value * 100 / countBase + '%' : '0' }" />
      </div>
      <div class="kinds">
        <div v-for="item in typeRows" :key="item.id">
          <div class="line">
            <el-icon :style="{ color: item.color }"><component :is="item.icon" /></el-icon>
            {{ t(item.key) }}<strong>{{ formatCount(item.value) }}</strong>
          </div>
          <div class="bar"><i :style="{ width: item.width + '%', background: item.color }" /></div>
        </div>
      </div>
      <div class="breakdown">
        <div class="summary">
          <h3><el-icon><Box /></el-icon>{{ t('overviewUi.overview') }}</h3>
          <div class="ratios">
            <div class="ring" :style="{ '--rate': (rate ?? 0) + '%' }">
              <strong>{{ rate == null ? '—' : rate + '%' }}</strong>
              {{ t('overviewUi.rate') }}
            </div>
            <div class="totals">
              {{ t('home.products') }}<strong>{{ formatCount(stats?.productCount) }}</strong>
              {{ t('home.alerts') }}<strong>{{ formatCount(stats?.alertCount) }}</strong>
            </div>
          </div>
        </div>
        <div class="products">
          <h3><el-icon><Link /></el-icon>{{ t('overviewUi.byProduct') }}<small>{{ t('home.devices') }}</small></h3>
          <div class="records">
            <div v-for="[name, value] in deviceGroups.products" :key="name" class="line">
              <el-icon><Cpu /></el-icon><span :title="name">{{ name }}</span><strong>{{ formatCount(value) }}</strong>
            </div>
            <span v-if="!deviceGroups.products.length">{{ devices ? t('app.empty') : '—' }}</span>
          </div>
        </div>
      </div>
      <footer>
        <span>{{ online == null ? '—' : t('home.onlineCount', { count: formatCount(online) }) }}</span>
        <router-link v-if="canOpenDevices" to="/iot/device">
          {{ t('overviewUi.manage') }}<el-icon><ArrowRight /></el-icon>
        </router-link>
      </footer>
    </section>

    <section class="panel geography">
      <header>
        <h2><el-icon><Location /></el-icon>{{ t('overviewUi.geo') }}</h2>
        <div class="modes">
          <button type="button" :aria-pressed="!listView" @click="listView = false">{{ t('home.map') }}</button>
          <button type="button" :aria-pressed="listView" @click="listView = true">{{ t('overviewUi.list') }}</button>
        </div>
      </header>
      <div class="geo-content" :class="{ 'list-mode': listView }">
        <ResourceState :status="model.devices.status" :error="model.devices.error" @retry="model.loadDevices">
          <DeviceMap fit-panel :devices="model.devices.data ?? []" />
        </ResourceState>
      </div>
    </section>

    <section class="panel notices">
      <header>
        <h2><el-icon><Bell /></el-icon>{{ t('home.notices') }}</h2>
        <RightToolbar v-model:show-search="filterVisible" @refresh="model.loadNotices" />
      </header>
      <el-input v-if="filterVisible" v-model="noticeFilter" :placeholder="t('home.notices')" clearable />
      <ResourceState :status="model.notices.status" :error="model.notices.error" @retry="model.loadNotices">
        <el-table :data="notices" height="100%" size="small">
          <el-table-column :label="t('home.notices')" min-width="155">
            <template #default="{ row }">
              <el-button link type="primary" :title="row.noticeTitle" @click="detail(row)">{{ row.noticeTitle }}</el-button>
            </template>
          </el-table-column>
          <el-table-column :label="t('home.noticeType')" width="90">
            <template #default="{ row }"><DictTag :options="types" :value="row.noticeType ?? ''" /></template>
          </el-table-column>
          <el-table-column prop="createTime" :label="t('home.time')" min-width="146" />
        </el-table>
      </ResourceState>
    </section>
    <section class="panel server">
      <header>
        <h2><el-icon><Odometer /></el-icon>{{ t('home.server') }}</h2>
        <el-button circle :icon="Refresh" :aria-label="t('app.refresh')" :title="t('app.refresh')"
          :disabled="model.server.status === 'loading'" @click="model.loadServer" />
      </header>
      <ResourceState :status="model.server.status" :error="model.server.error" @retry="model.loadServer">
        <div v-for="(item, index) in serverUsage" :key="item.key" class="gauge">
          <div class="line">
            {{ t(item.key) }}<strong>{{ gauges[index] == null ? '—' : gauges[index] + '%' }}</strong>
          </div>
          <div class="bar"><i :style="{ width: (gauges[index] ?? 0) + '%' }" /></div>
        </div>
        <button type="button" class="details-button" aria-controls="overview-server" :aria-expanded="serverExpanded"
          @click="serverExpanded = !serverExpanded">
          {{ t(serverExpanded ? 'overviewUi.close' : 'overviewUi.open') }}<el-icon><ArrowRight /></el-icon>
        </button>
      </ResourceState>
    </section>
    <section class="panel metrics">
      <header><h2><el-icon><DataAnalysis /></el-icon>{{ t('overviewUi.usage') }}</h2></header>
      <ResourceState :status="model.statistics.status" :error="model.statistics.error" @retry="model.loadStatistics">
        <div class="records">
          <div v-for="item in metrics" :key="item.field" class="line">
            <el-icon><component :is="item.icon" /></el-icon>
            {{ t(item.key) }}<strong>{{ formatCount(stats?.[item.field]) }}</strong>
          </div>
        </div>
      </ResourceState>
    </section>

    <section v-if="model.server.status === 'success' && model.server.data"
      id="overview-server" class="panel server-full" :hidden="!serverExpanded">
      <h2>{{ t('home.server') }}</h2>
      <div v-if="serverExpanded" class="server-charts">
        <MetricChart v-for="item in serverUsage" :key="item.key" :title="t(item.key)" :used="item.value" :free="item.free" />
      </div>
      <ServerDetails :server="model.server.data" />
    </section>
    <footer class="resources">
      <span>FastBee · {{ t('home.title') }}</span>
      <a href="https://fastbee.cn/doc" target="_blank" rel="noopener noreferrer">{{ t('home.docs') }}</a>
      <a href="https://fastbee.cn" target="_blank" rel="noopener noreferrer">{{ t('home.website') }}</a>
      <el-popover trigger="click" width="240">
        <img :src="mobileQr" :alt="t('home.mobile')" style="width:100%;height:auto" />
        <template #reference><el-button link>{{ t('home.mobile') }}</el-button></template>
      </el-popover>
      <span v-if="lastRefresh" class="updated">{{ t('overviewUi.updated') }} {{ lastRefresh }}</span>
      <el-button link type="primary" :loading="busy" :icon="Refresh" @click="refresh">{{ t('app.refresh') }}</el-button>
    </footer>
    <el-dialog v-model="noticeOpen" :title="notice.data?.noticeTitle ?? t('home.notices')" destroy-on-close>
      <ResourceState :status="notice.status" :error="notice.error">
        <RichText :content="notice.data?.noticeContent ?? ''" />
      </ResourceState>
    </el-dialog>
  </div>
</template>

<style scoped>
.overview {
  --accent: var(--fb-accent, var(--el-color-primary));
  --ink: var(--fb-text, var(--el-text-color-primary));
  --muted: var(--fb-muted, var(--el-text-color-secondary));
  --surface: var(--fb-surface, var(--el-bg-color));
  --rail: var(--fb-panel, var(--el-fill-color-light));
  --line: var(--fb-border, var(--el-border-color-light));
  /* 在导航和页签分配完空间后，再按上下两排的内容比例分配剩余高度。 */
  height: 100%;
  min-height: 492px;
  grid-template-rows: minmax(0, 1.7fr) minmax(0, 1fr) auto;
  display: grid;
  grid-template-columns: minmax(0, 44fr) minmax(0, 26fr) minmax(0, 29fr);
  gap: 12px;
  color: var(--ink);
  font-size: 12px;
  line-height: 1.4;
  font-variant-numeric: tabular-nums;
}
.panel {
  min-width: 0;
  border-radius: 12px;
  background: var(--surface);
  padding: 0 16px;
  box-shadow: var(--fb-shadow, 0 2px 12px rgb(32 61 102 / 3%));
}
header, footer, h1, h2, h3, .line, .total, a, .details-button {
  display: flex;
  align-items: center;
  gap: 8px;
}
header {
  justify-content: space-between;
  min-height: 50px;
}
.overview h1, .overview h2, .overview h3 {
  text-align: left;
  font-size: 14px;
  line-height: 1.4;
  font-weight: 600;
  color: var(--ink);
  margin: 0;
}
.assets h1, .geography h2 { font-size: 16px; }
h1 .el-icon, h2 .el-icon {
  width: 32px;
  height: 32px;
  border-radius: 9px;
  font-size: 17px;
  color: var(--accent);
  background: color-mix(in srgb, currentColor 9%, var(--surface));
}
.overview h3 {
  min-height: 22px;
  font-size: 12px;
  font-weight: 500;
}
h3 .el-icon { font-size: 14px; color: var(--muted); }
h3 small, .line strong { margin-left: auto; }
h3 small, footer, .total {
  font-size: 11px;
  font-weight: 400;
  color: var(--muted);
}
.line {
  gap: 6px;
  min-width: 0;
}
.line .el-icon { font-size: 16px; }
strong {
  color: var(--ink);
  font-weight: 500;
  font-size: 18px;
  line-height: 1.2;
}
.assets {
  display: grid;
  grid-template-rows: auto auto auto auto 1fr auto;
  min-height: 0;
  padding: 6px 16px 0;
  background: linear-gradient(120deg, color-mix(in srgb, var(--accent) 4%, var(--surface)), var(--surface) 70%);
}
.total { align-items: baseline; }
.total strong {
  font-size: 30px;
  color: var(--accent);
  font-weight: 600;
}
.states, .kinds {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  padding: 6px 0;
}
.states { color: var(--muted); }
.dot { width: 6px; height: 6px; border-radius: 50%; flex: none; }
.segments {
  display: flex;
  height: 8px;
  margin: 3px 0 7px;
  mask-image: repeating-linear-gradient(to right, #000 0 8px, transparent 8px 13px);
  background: var(--rail);
}
.kinds {
  grid-template-columns: repeat(3, minmax(0, 1fr));
  border-block: 1px solid var(--line);
  font-size: 11px;
}
.bar {
  height: 4px;
  margin-top: 5px;
  background: var(--rail);
  border-radius: 4px;
}
.bar i { display: block; height: 100%; background: var(--accent); border-radius: inherit; }
.breakdown {
  display: grid;
  grid-template-columns: minmax(0, 52fr) minmax(0, 48fr);
  margin: 10px 0;
}
.products, .summary, .records, .metrics, .server, .geography {
  display: flex;
  flex-direction: column;
}
.products {
  padding-left: 14px;
  border-left: 1px solid var(--line);
  min-width: 0;
}
.summary { padding-right: 14px; }
.ratios {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: clamp(10px, 2vw, 36px);
  color: var(--muted);
  font-size: 11px;
}
.ring {
  position: relative;
  isolation: isolate;
  display: grid;
  align-content: center;
  justify-items: center;
  width: min(55%, 16dvh, 200px);
  aspect-ratio: 1;
  border-radius: 50%;
  background: conic-gradient(#49b5a5 var(--rate), color-mix(in srgb, #49b5a5 14%, var(--surface)) var(--rate));
}
.ring::before {
  content: '';
  position: absolute;
  inset: 7px;
  z-index: -1;
  background: var(--surface);
  border-radius: inherit;
}
.ring strong { font-size: clamp(16px, 1.55vw, 23px); }
.totals { display: grid; gap: 3px; }
.totals strong { font-size: 21px; }
.totals strong:first-child { color: #2fa895; margin-bottom: 6px; }
.records {
  flex: 1;
  gap: 6px;
  margin-top: 5px;
}
.records .line {
  --tint: var(--accent);
  background: color-mix(in srgb, var(--tint) 8%, var(--surface));
  border-radius: 8px;
  min-height: 28px;
  padding: 3px 9px;
}
.records .line:nth-child(2) { --tint: #209d89; }
.records .line:nth-child(3) { --tint: #e8992d; }
.records .line:nth-child(4) { --tint: #7289ae; }
.records .el-icon { color: var(--tint); }
.products .records { justify-content: space-around; }
.products .line {
  font-size: 11px;
  flex: 1;
  max-height: 18%;
}
.products strong { font-size: 14px; }
.products span {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.assets footer {
  justify-content: space-between;
  border-top: 1px solid var(--line);
  min-height: 30px;
}
.modes button, .details-button {
  background: none;
  border: 0;
  color: var(--accent);
  cursor: pointer;
}
a { color: var(--accent); }
a:hover, .details-button:hover { text-decoration: underline; }

.geography {
  --geo-inset: 16px;
  grid-column: 2 / -1;
  padding: 0;
  overflow: hidden;
  border-radius: 7px;
  border: 1px solid var(--line);
}
.geography header {
  min-height: 56px;
  padding: 0 var(--geo-inset);
  border-bottom: 1px solid var(--line);
}
.modes {
  display: flex;
  padding: 2px;
  background: var(--rail);
  border-radius: 8px;
}
.modes button {
  padding: 4px 9px;
  color: var(--muted);
  border-radius: 6px;
}
.modes button:hover { color: var(--accent); }
.modes button[aria-pressed="true"] {
  background: var(--surface);
  color: var(--accent);
  box-shadow: 0 1px 4px rgb(28 62 99 / 7%);
}
.geo-content {
  position: relative;
  isolation: isolate;
  overflow: auto;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  height: 0;
}
.geo-content :deep(.device-legend) {
  align-items: center;
  margin: 0;
  padding: 10px var(--geo-inset);
}
/* 以在线设备图例为基准，首列表头与设备链接共用同一左边距。 */
.geo-content :deep(.el-table tr > .el-table__cell:first-child .cell) {
  padding-inline-start: var(--geo-inset);
}
.geo-content :deep(.el-table .el-button.is-link) {
  justify-content: flex-start;
  text-align: start;
  white-space: normal;
  overflow-wrap: anywhere;
  max-width: 100%;
}
.geo-content :deep(.device-legend strong) { font-size: 12px; }
.geo-content :deep(.device-legend + .el-empty) { padding: 0 16px 10px; }
.geo-content :deep(.device-legend + .el-empty .el-empty__image) { display: none; }
.geo-content :deep(.el-empty__description) { margin: 0; }
.geo-content :deep(.el-empty__description p) { font-size: 12px; }
.geo-content :deep(.device-map) { height: 100%; }

.geo-content:not(.list-mode) :deep(.device-legend:has(+ div .device-map):not(:has(+ div .el-alert))) {
  position: absolute;
  inset: 12px auto auto 12px;
  z-index: 1;
  background: var(--surface);
  border-radius: 5px;
  box-shadow: 0 2px 10px rgb(16 42 80 / 10%);
}
.geo-content:not(.list-mode) :deep(div:has(.device-map):not(:has(.el-alert)) + .el-table),
.geo-content.list-mode :deep(.device-legend + .el-empty),
.geo-content :deep(.el-alert + .device-map) { display: none; }
.geo-content :deep(.device-legend + div:has(.el-alert)) { flex: none; height: auto; }
.geo-content.list-mode :deep(.device-legend + div:has(.device-map)) {
  position: absolute;
  inset: 0;
  visibility: hidden;
}
.geo-content :deep(.device-details) {
  position: absolute;
  inset: 0 0 0 auto;
  width: min(340px, 95%);
  overflow: auto;
  z-index: 4;
  padding: 14px;
  margin: 0;
  background: var(--surface);
  box-shadow: -2px 0 20px rgb(26 54 91 / 12%);
}
.geo-content :deep(.device-details h3) { margin: 0; }

.notices, .server, .metrics, .assets { min-height: 0; overflow: auto; }
.notices { display: flex; flex-direction: column; padding-bottom: 6px; }
.notices :deep(.el-table), .geo-content :deep(> .el-table) { min-height: 0; flex: 1; }
.notices :deep(.el-input), .geo-content :deep(.device-legend), .geo-content :deep(.el-empty) { flex: none; }
.notices :deep(.el-table .cell) { line-height: 20px; }
.notices :deep(.el-table .el-table__cell) { padding-block: 4px; }
.geo-content :deep(.device-legend + div:has(.device-map)) { min-height: 0; flex: 1; }
.notices :deep(.toolbar) { margin: 0; }
.notices :deep(.el-input) { margin-bottom: 5px; }
.notices :deep(.el-table th.el-table__cell) { padding: 6px 0; }
.notices :deep(.el-table .el-button) { max-width: 100%; }
.notices :deep(.el-table .el-button span) {
  display: block;
  text-overflow: ellipsis;
  overflow: hidden;
}
.server h2 .el-icon { color: #6691c3; }
.gauge {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
}
.gauge:nth-child(3) .bar i { background: #45bda9; }
.gauge:nth-child(4) .bar i { background: #e3b776; }
.details-button { align-self: flex-end; padding: 8px 0 10px; }
.details-button[aria-expanded="true"] .el-icon { transform: rotate(90deg); }
.server-full, .resources { grid-column: 1 / -1; }
.server-full { padding: 16px; overflow: auto; }
.server-full[hidden] { display: none; }
.server-charts { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; }
.metrics h2 .el-icon { color: #209d89; }
.metrics .records { margin: 0 0 14px; gap: 9px; }
.metrics .line { flex: 1; padding: 4px 12px; }
.resources { flex-wrap: wrap; gap: 8px 16px; padding-inline: 0; }
.resources .updated { margin-left: auto; }
.resources a, .resources :deep(.el-button:not(.el-button--primary)) { color: var(--muted); }
.resources a:hover { color: var(--accent); }
.resources :deep(.el-button) { font-size: inherit; padding: 0; }
.panel :deep(.el-empty), .panel :deep(.el-result) { padding: 12px 0; }
.panel :deep(.el-empty__image) { width: 84px; }
.panel :deep(.el-result__icon svg) { width: 36px; height: 36px; }
.panel :deep(.el-result__title p) { font-size: 14px; }
.panel :deep(.el-result__extra), .panel :deep(.el-result__title) { margin-top: 10px; }
/* 展开服务器详情时，详情自然向下延伸，概览和页脚不被压缩。 */
.overview:has(.server-full:not([hidden])) {
  height:auto;
  grid-template-rows: minmax(355px, 51dvh) minmax(220px, 30dvh) auto auto;
}
@media (min-height: 840px) {
  .overview { font-size: 13px; }
  .assets { padding-top: 10px; }
  .assets header, .geography header { min-height: 62px; }
  .states, .kinds { padding-block: 10px; }
  .products .line, .kinds, .ratios, footer, .total { font-size: 12px; }
  .products strong { font-size: 16px; }
  .totals strong { font-size: 24px; }
  .breakdown { margin-block: 14px; }
  .notices :deep(.el-table .el-table__cell) { padding-block: 8px; }
}
@media (min-height: 1000px) {
  .assets header, .geography header { min-height: 74px; }
  .states, .kinds { padding-block: 14px; }
  .records { gap: 10px; }
  .assets footer { min-height: 42px; }
  .products .line, .kinds, .ratios, footer, .total { font-size: 13px; }
  .metrics .records { gap: 14px; margin-bottom: 18px; }
}
@media (max-height: 740px) {
  .overview { row-gap: 8px; }
  .assets { padding-top: 2px; }
  .states, .kinds { padding-block: 4px; }
  .breakdown { margin-block: 7px; }
  .notices header, .server header, .metrics header, .assets header { min-height: 44px; }
  .metrics .records { gap: 6px; margin-bottom: 10px; }
}
@media (max-height: 670px) {
  .overview { row-gap: 6px; }
  .notices header, .server header, .metrics header, .assets header { min-height: 36px; }
  .geography header { min-height: 42px; }
  .states, .kinds { padding-block: 2px; }
  .assets footer { min-height: 24px; }
  .breakdown { margin-block: 5px; }
  .products .records,.metrics .records { gap: 3px; margin-block: 2px; }
  .records .line { min-height: 22px; padding-block: 1px; }
  .details-button { padding-block: 4px; }
  .segments { margin-block: 2px; }
  .ring { width: min(50%, 92px); }
}
@container dashboard (max-width: 1060px) {
  .overview { grid-template-columns: minmax(0, 48fr) minmax(0, 25fr) minmax(0, 27fr); }
  .assets { padding-inline: 16px; }
  .ratios { gap: 10px; }
  .states, .kinds { gap: 8px; }
  .states .line, .kinds .line { gap: 4px; }
  .metrics .line { padding-inline: 8px; }
  .summary { padding-right: 9px; }
  .products { padding-left: 9px; }
}
@container dashboard (max-width: 920px) {
  .overview, .overview:has(.server-full:not([hidden])) {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    grid-template-rows: none;
    height: auto;
  }
  .geography, .assets, .notices { grid-column: 1 / -1; }
  .assets { min-height: max(368px, 42dvh); }
  .geography { height: max(320px, 46dvh); }
  .notices { height: max(235px, 30dvh); }
  .server, .metrics { min-height: max(220px, 26dvh); }
}
@container dashboard (max-width: 650px) {
  .overview, .overview:has(.server-full:not([hidden])), .server-charts { grid-template-columns: minmax(0, 1fr); }
  .states { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .kinds { grid-template-columns: auto; }
  .breakdown { grid-template-columns: auto; gap: 12px; }
  .summary { padding: 0; }
  .ratios { margin-top: 6px; }
  .products { padding-left: 0; border: 0; }
  header, .assets footer { flex-wrap: wrap; padding: 8px 0; }
  .total { margin-left: auto; }
  .total strong { font-size: 24px; }
  .resources { justify-content: flex-start; }
  .resources .updated { margin-left: 0; }
  .geography header { padding-block: 6px; }
  .geography { --geo-inset: 12px; }
  .panel:not(.geography) { padding-inline: 12px; }
  a, .details-button, .modes button, .resources :deep(.el-button) { min-height: 44px; }
  header :deep(.el-button.is-circle) { width: 44px; height: 44px; }
}
</style>
