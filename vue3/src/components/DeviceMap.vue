<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref, watch } from 'vue';
import type { DeviceSummary } from '../types';
import { loadMap, type BaiduMap, type MapMarker } from '../utils/external-sdk';
import { useServices } from '../core/services';
import { escapeHtml } from '../utils/sanitize';
const props = defineProps<{ devices: DeviceSummary[]; fitPanel?: boolean }>(), s = useServices(), element = ref<HTMLElement>(), error = ref(''), busy = ref(false), selected = ref<DeviceSummary>();
const key = import.meta.env.VITE_APP_BAIDU_AK ?? '';
const states = [{ value:'1', key:'home.inactive', color:'#E69A18' },{ value:'2', key:'home.disabled', color:'#E34D59' },{ value:'3', key:'home.online', color:'#18A66A' },{ value:'4', key:'home.offline', color:'#718096' }];
const online = computed(() => props.devices.filter(device => String(device.status) === '3').length);
const coordinates = computed(() => props.devices.map(device => ({ ...device, lng:Number(device.longitude), lat:Number(device.latitude) })).filter(device => device.longitude !== null && device.longitude !== undefined && device.longitude !== '' && device.latitude !== null && device.latitude !== undefined && device.latitude !== '' && Number.isFinite(device.lng) && Number.isFinite(device.lat) && Math.abs(device.lng) <= 180 && Math.abs(device.lat) <= 90));
let map: BaiduMap | undefined, mapElement: HTMLElement | undefined, generation = 0, active = false;
let listeners: Array<{ marker: MapMarker; event: string; handler: () => void }> = [];
function state(device: DeviceSummary) { return states.find(item => item.value === String(device.status)); }
function location(device: DeviceSummary) { return s.t(({ '1':'home.locationAuto', '2':'home.locationDevice', '3':'home.locationCustom' } as Record<string,string>)[String(device.locationWay)] ?? 'app.unknown'); }
function hasId(device: DeviceSummary) { return device.deviceId !== undefined && device.deviceId !== null && device.deviceId !== ''; }
/** 保留旧首页设备详情的路径和查询参数；目标业务页继续由P3迁移。 */
function openDevice(device: DeviceSummary) {
  if (hasId(device)) void s.router.push({ path:'/iot/device-edit', query:{ deviceId:String(device.deviceId), t:String(Date.now()) } }).catch(() => s.ui.warning(s.t('request.failed')));
}
function clearMarkers() { for (const item of listeners) item.marker.removeEventListener(item.event,item.handler); listeners = []; map?.clearOverlays(); }
let resizeObserver: ResizeObserver | undefined;
function stopObserving() {
  resizeObserver?.disconnect();
  resizeObserver = undefined;
}
// 侧栏和标签栏切换也会改变地图可用空间，不依赖窗口 resize 事件。
function observeMap() {
  if (!mapElement || !map?.checkResize || resizeObserver || typeof ResizeObserver === 'undefined') return;
  resizeObserver = new ResizeObserver(([entry]) => {
    if (active && entry?.target === mapElement && entry.contentRect.width && entry.contentRect.height) {
      map?.checkResize?.();
    }
  });
  resizeObserver.observe(mapElement);
}
function discardMap() { stopObserving(); clearMarkers(); map?.disableScrollWheelZoom(); map = undefined; mapElement = undefined; }
function listen(marker: MapMarker, event: string, handler: () => void) { marker.addEventListener(event,handler); listeners.push({ marker,event,handler }); }
/** SDK标签只写转义状态；动态设备详情由Vue文本插值安全渲染。 */
async function draw() {
  const version = ++generation; clearMarkers(); busy.value = false; error.value = '';
  if (!active || !key || !coordinates.value.length || !element.value) { discardMap(); return; }
  busy.value = true;
  try {
    const sdk = await loadMap(key); if (version !== generation || !active || !element.value) return;
    if (mapElement !== element.value) { discardMap(); map = new sdk.Map(element.value); mapElement = element.value; }
    const first = coordinates.value[0]; if (!map || !first) return;
    observeMap();
    map.centerAndZoom(new sdk.Point(first.lng,first.lat),6); map.enableScrollWheelZoom();
    for (const device of coordinates.value) {
      const marker = new sdk.Marker(new sdk.Point(device.lng,device.lat)), status = state(device), label = new sdk.Label(escapeHtml(s.t(status?.key ?? 'app.unknown')));
      label.setStyle({ color:status?.color ?? '#718096', borderColor:status?.color ?? '#718096', padding:'2px 4px' });
      marker.setLabel(label); marker.setTitle((device.deviceName ?? s.t('app.unknown')) + ' · ' + s.t(status?.key ?? 'app.unknown'));
      listen(marker,'mouseover',() => { selected.value = device; });
      listen(marker,'click',() => { selected.value = device; openDevice(device); });
      map.addOverlay(marker);
    }
  } catch { if (version === generation) error.value = s.t('home.mapFailed'); }
  finally { if (version === generation) busy.value = false; }
}
function activate() { if (!active) { active = true; void draw(); } }
function suspend() { stopObserving(); active = false; generation++; busy.value = false; clearMarkers(); map?.disableScrollWheelZoom(); }
onMounted(activate); onActivated(activate); onDeactivated(suspend); onBeforeUnmount(() => { suspend(); discardMap(); });
watch([() => props.devices,() => s.preferences.language],() => {
  if (selected.value) selected.value = props.devices.find(device => device.deviceId === selected.value?.deviceId);
  if (active) void draw();
},{ deep:true, flush:'post' });
</script>
<template>
<div class="device-legend"><strong role="status">{{ s.t('home.onlineCount',{ count:online }) }}</strong><span v-for="item in states" :key="item.value" :style="{ color:item.color }">{{ s.t(item.key) }}</span></div>
<el-empty v-if="!key" :description="s.t('home.mapMissing')" /><el-empty v-else-if="!coordinates.length" :description="s.t('home.mapNoCoordinates')" />
<div v-else v-loading="busy"><el-alert v-if="error" :title="error" type="error" :closable="false"><el-button @click="draw">{{ s.t('app.retry') }}</el-button></el-alert><div ref="element" class="device-map" :aria-label="s.t('home.map')" role="region" /></div>
<el-table :data="devices" :height="fitPanel ? '100%' : undefined" :max-height="fitPanel ? undefined : 240" @row-click="selected = $event">
  <el-table-column prop="deviceName" :label="s.t('home.deviceName')" min-width="160"><template #default="{ row }"><el-button link type="primary" @click.stop="selected = row">{{ row.deviceName ?? s.t('app.unknown') }}</el-button></template></el-table-column>
  <el-table-column :label="s.t('home.status')" min-width="100"><template #default="{ row }"><span :style="{ color:state(row)?.color }">{{ s.t(state(row)?.key ?? 'app.unknown') }}</span></template></el-table-column>
  <el-table-column prop="networkAddress" :label="s.t('home.address')" min-width="160" />
  <el-table-column :label="s.t('app.actions')" min-width="120"><template #default="{ row }"><el-button link type="primary" :disabled="!hasId(row)" @click.stop="openDevice(row)">{{ s.t('home.openDevice') }}</el-button></template></el-table-column>
</el-table>
<aside v-if="selected" class="device-details" aria-live="polite"><div class="page-heading"><h3>{{ s.t('home.deviceDetails') }}</h3><el-button link @click="selected = undefined">{{ s.t('app.close') }}</el-button></div>
<el-descriptions :column="1" border>
  <el-descriptions-item :label="s.t('home.deviceName')">{{ selected.deviceName ?? s.t('app.unknown') }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.serialNumber')">{{ selected.serialNumber ?? s.t('app.unknown') }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.status')">{{ s.t(state(selected)?.key ?? 'app.unknown') }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.shadow')">{{ s.t(String(selected.isShadow) === '1' ? 'home.enabled' : String(selected.isShadow) === '0' ? 'home.disabled' : 'app.unknown') }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.productName')">{{ selected.productName ?? s.t('app.unknown') }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.firmwareVersion')">{{ selected.firmwareVersion ?? s.t('app.unknown') }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.activeTime')">{{ selected.activeTime ?? s.t('app.unknown') }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.locationWay')">{{ location(selected) }}</el-descriptions-item>
  <el-descriptions-item :label="s.t('home.address')">{{ selected.networkAddress ?? s.t('app.unknown') }}</el-descriptions-item>
</el-descriptions><el-button type="primary" :disabled="!hasId(selected)" @click="openDevice(selected)">{{ s.t('home.openDevice') }}</el-button></aside>
</template>
<style scoped>.device-map{height:360px;min-width:0}.device-legend{display:flex;flex-wrap:wrap;gap:12px;margin:12px 0}.device-legend strong{margin-right:auto;color:var(--el-text-color-primary)}.device-details{margin-top:16px;overflow-wrap:anywhere}.device-details>.el-button{margin-top:12px}</style>
