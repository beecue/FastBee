<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';
import { useServices } from '../../../core/services';
import { allowedRoute } from '../../../core/navigation';
import { hasAnyPermission } from '../../../utils/security';
import { loadMap, type BaiduMap, type MapMarker } from '../../../utils/external-sdk';
import { escapeHtml } from '../../../utils/sanitize';
import type { DeviceSummary } from '../../../types';

const props = defineProps<{ devices: DeviceSummary[] }>();
const s = useServices(), t = s.t;
const key = import.meta.env.VITE_APP_BAIDU_AK ?? '';
const states = [
  { key: 'home.inactive', color: '#f6c76b' }, { key: 'home.disabled', color: '#ff8797' },
  { key: 'home.online', color: '#40d5ac' }, { key: 'home.offline', color: '#a3b5cc' },
];
const status = (d: DeviceSummary) => states[Number(d.status) - 1];
const location = (d: DeviceSummary) => t(['home.locationAuto', 'home.locationDevice', 'home.locationCustom'][Number(d.locationWay) - 1] ?? 'app.unknown');
function coordinate(value: DeviceSummary['longitude'], limit: number) {
  if (typeof value !== 'number' && (typeof value !== 'string' || !/^[+-]?(?:\d+(?:\.\d*)?|\.\d+)$/.test(value.trim()))) return;
  const n = Number(value);
  if (Number.isFinite(n) && Math.abs(n) <= limit) return n;
}
const points = computed(() => props.devices.flatMap(device => {
  const lng = coordinate(device.longitude, 180), lat = coordinate(device.latitude, 90);
  return lng === undefined || lat === undefined ? [] : [{ device, lng, lat }];
}));
const element = ref<HTMLDivElement>(), selected = ref<DeviceSummary>(), busy = ref(false), failed = ref(false);
const canOpen = computed(() => hasAnyPermission(s.user.permissions, ['iot:device:query']) &&
  allowedRoute(s.router.resolve('/iot/device-edit'), s.user.roles, s.user.permissions));
let map: BaiduMap | undefined, active = false, generation = 0;
let center: { lng: number; lat: number } | undefined;
const cleanup: Array<() => void> = [];
function removePoints() {
  cleanup.splice(0).forEach(remove => remove());
  map?.clearOverlays();
}
function discard() {
  removePoints();
  map?.disableScrollWheelZoom();
  map = undefined;
  center = undefined;
}
function open(device: DeviceSummary) {
  const deviceId = String(device.deviceId ?? '');
  if (!active || s.router.currentRoute.value.name !== 'BigScreen' || !canOpen.value || !/^[1-9]\d*$/.test(deviceId)) return;
  void s.router.push({ path: '/iot/device-edit', query: { deviceId, t: String(Date.now()) } });
}
function bind(marker: MapMarker, event: string, handle: () => void) {
  marker.addEventListener(event, handle);
  cleanup.push(() => marker.removeEventListener(event, handle));
}
async function draw() {
  const version = ++generation;
  removePoints();
  busy.value = failed.value = false;
  if (!active || !element.value || !key || !points.value.length) { discard(); return; }
  busy.value = true;
  try {
    const sdk = await loadMap(key);
    if (!active || generation !== version || !element.value) return;
    if (!map) {
      map = new sdk.Map(element.value);
      map.enableScrollWheelZoom();
    }
    // 仅在基准位置改变时跟随，避免例行刷新把用户拖动或缩放的视野复位。
    const { lng, lat } = points.value[0];
    if (center?.lng !== lng || center.lat !== lat) {
      map.centerAndZoom(new sdk.Point(lng, lat), 6);
      center = { lng, lat };
    }
    for (const { device, lng, lat } of points.value) {
      const marker = new sdk.Marker(new sdk.Point(lng, lat));
      const state = status(device), description = t(state?.key ?? 'app.unknown');
      const label = new sdk.Label(escapeHtml(description));
      label.setStyle({ backgroundColor: '#101827', color: state?.color ?? '#eef4ff', border: 'none', padding: '3px 6px' });
      marker.setLabel(label);
      marker.setTitle((device.deviceName ?? '—') + ' · ' + description);
      bind(marker, 'mouseover', () => { if (version === generation) selected.value = device; });
      bind(marker, 'click', () => {
        if (version !== generation) return;
        selected.value = device;
        open(device);
      });
      map.addOverlay(marker);
    }
  } catch {
    if (version === generation) { discard(); selected.value = undefined; failed.value = true; }
  } finally {
    if (version === generation) busy.value = false;
  }
}

function start() { if (!active) { active = true; void draw(); } }
function stop() { active = false; generation++; discard(); selected.value = undefined; }
onMounted(start);
onActivated(start);
onDeactivated(stop);
onBeforeUnmount(stop);
watch([points, () => s.preferences.language], () => {
  if (selected.value) selected.value = points.value.find(p => p.device.deviceId === selected.value?.deviceId)?.device;
  if (active) void draw();
}, { flush: 'post' });
</script>

<template>
  <div class="distribution">
    <div class="legend">
      <strong>{{ t('screen.points', { count: points.length, total: devices.length }) }}</strong>
      <span v-for="state in states" :key="state.key" :style="{ color: state.color }">● {{ t(state.key) }}</span>
    </div>
    <div class="surface">
      <div v-if="key && points.length" ref="element" role="region" :aria-label="t('home.map')" class="map" />
      <div v-if="!key || !points.length || failed || busy" class="hint" role="status">
        {{ t(!key ? 'home.mapMissing' : !points.length ? 'home.mapNoCoordinates' : failed ? 'home.mapFailed' : 'app.loading') }}
        <button v-if="failed" type="button" @click="draw">{{ t('app.retry') }}</button>
      </div>
      <aside v-if="selected">
        <div><strong>{{ selected.deviceName }}</strong><button type="button" @click="selected = undefined">{{ t('app.close') }}</button></div>
        <div>{{ t('home.serialNumber') }} <b>{{ selected.serialNumber ?? '—' }}</b></div>
        <div>{{ t('home.status') }} <b>{{ t(status(selected)?.key ?? 'app.unknown') }}</b></div>
        <div>{{ t('home.shadow') }} <b>{{ t(String(selected.isShadow) === '1' ? 'home.enabled' : String(selected.isShadow) === '0' ? 'home.disabled' : 'app.unknown') }}</b></div>
        <div>{{ t('home.productName') }} <b>{{ selected.productName ?? '—' }}</b></div>
        <div>{{ t('home.firmwareVersion') }} <b>{{ selected.firmwareVersion ?? '—' }}</b></div>
        <div>{{ t('home.activeTime') }} <b>{{ selected.activeTime ?? '—' }}</b></div>
        <div>{{ t('home.locationWay') }} <b>{{ location(selected) }}</b></div>
        <div>{{ t('home.address') }} <b>{{ selected.networkAddress ?? '—' }}</b></div>
        <button v-if="canOpen" type="button" @click="open(selected)">{{ t('home.openDevice') }}</button>
      </aside>
    </div>
  </div>
</template>
<style scoped>
.distribution { height: 100%; display: grid; grid-template-rows: auto 1fr; gap: 10px; }
.legend, aside div { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.legend { color: var(--muted); font-size: 15px; flex-wrap: wrap; }
.legend strong { margin-right: auto; font-size: 16px; }
.surface { position: relative; border-radius: 6px; overflow: hidden; background: var(--surface); }
.map, .hint { position: absolute; inset: 0; }
.hint { display: flex; gap: 14px; align-items: center; justify-content: center; color: var(--muted); }
aside { position: absolute; top: 12px; right: 12px; width: 340px; border: 1px solid var(--line); border-radius: 8px; background: var(--panel); box-shadow: 0 8px 28px #0005; padding: 18px; font-size: 15px; max-height: calc(100% - 24px); overflow: auto; }
aside div { margin-bottom: 12px; color: var(--muted); overflow-wrap: anywhere; }
b, strong { font-weight: 600; color: var(--light); }
</style>
