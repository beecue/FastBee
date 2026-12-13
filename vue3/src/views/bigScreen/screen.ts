import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watch } from 'vue';
import { createApi } from '../../api';
import { createNettyApi } from '../../api/iot/netty';
import { createFunctionLogApi } from '../../api/iot/functionLog';
import { useServices } from '../../core/services';
import { hasAnyPermission } from '../../utils/security';
import { entity, type Entity } from '../../types/admin';
import type { LoadStatus } from '../../types';
import type { HttpClient } from '../../utils/request';

export interface Settings { isScale: boolean; sbtxSwiper: boolean; ssyjSwiper: boolean }
export interface Reading<T = unknown> {
  status: LoadStatus;
  data?: T;
  updated: string;
  refresh: () => void;
}
export function count(value: unknown) {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0 ? value : null;
}
export function clock(date: Date) {
  const pad = (n: number) => String(n).padStart(2, '0');
  return date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' ' +
    [date.getHours(), date.getMinutes(), date.getSeconds()].map(pad).join(':');
}
export const statFields = ['connection', 'session', 'subscription', 'retain'];
export const totalFields = ['send_total', 'receive_total'];
export const metricFields = ['today_received', 'today_send', 'subscribe_total', ...totalFields, 'auth_total', 'connect_total'];
const statKeys = statFields.flatMap(key => [key + '_count', key + '_total']);
export function hasNumbers(row: Entity, keys: string[]) {
  return keys.some(key => count(row[key]) !== null);
}

/** 每个页面实例独占轮询和在途请求。更新数据时保留已挂载的面板，切换身份时立即清空。 */
export function useScreen() {
  const s = useServices();
  const active = ref(false), paused = ref(false);
  const session = computed(() => active.value && s.user.ready && !!s.user.token && !s.user.needChangePwd &&
    s.router.currentRoute.value.name === 'BigScreen');
  let controller = new AbortController();
  const client: HttpClient = {
    ...s.http,
    request: config => s.http.request({ ...config, silent: true, signal: controller.signal }),
  };
  const api = createApi(client), mqtt = createNettyApi(client), functions = createFunctionLogApi(client);
  const allowed = (permission: string) => !permission || hasAnyPermission(s.user.permissions, [permission]);

  function source<T>(permission: string, fetch: () => Promise<T>, present: (data: T) => boolean) {
    const state = reactive({ status: 'idle', updated: '', refresh }) as Reading<T>;
    function reset(clear: boolean) {
      if (clear || !allowed(permission)) {
        state.data = undefined;
        state.updated = '';
        state.status = allowed(permission) ? 'idle' : 'forbidden';
      } else if (state.status === 'loading') {
        state.status = state.data === undefined ? 'idle' : 'success';
      }
    }
    async function refresh() {
      if (!session.value || paused.value || state.status === 'loading' || !allowed(permission)) return;
      const { signal } = controller;
      state.status = 'loading';
      try {
        const data = await fetch();
        if (signal.aborted) return;
        state.updated = clock(new Date());
        state.status = present(data) ? 'success' : 'empty';
        state.data = state.status === 'success' ? data : undefined;
      } catch (error) {
        if (signal.aborted) return;
        state.data = undefined;
        state.status = entity(error).kind === 'forbidden' ? 'forbidden' : 'error';
      }
    }
    return { state, reset };
  }

  const statistics = source('iot:device:query', async () => (await api.statistics()).data ?? {},
    row => [row.deviceCount, row.deviceOnlineCount, row.alertCount].some(v => count(v) !== null));
  const devices = source('iot:device:list', async () => (await api.devices()).rows ?? [], rows => rows.length > 0);
  const server = source('monitor:server:list', async () => (await api.server()).data ?? {},
    row => [row.sys, row.cpu, row.mem, row.jvm, row.sysFiles?.[0]].some(item => item && Object.keys(item).length));
  const stats = source('', async () => entity((await mqtt.getNettyMqttStats()).data), row => hasNumbers(row, statKeys));
  const metrics = source('', async () => entity((await mqtt.statisticNettyMqtt({})).data), row => hasNumbers(row, metricFields));
  const monitor = source('iot:device:list', async () => (await api.deviceLogs(1, 20)).rows ?? [], rows => rows.length > 0);
  const alerts = source('iot:log:list', async () => (await functions.listLog({ pageNum: 1, pageSize: 5 })).rows ?? [], rows => rows.length > 0);
  const regular = [statistics, server, stats, metrics, monitor, alerts];

  let minute: ReturnType<typeof setInterval> | undefined, map: ReturnType<typeof setInterval> | undefined;
  function stop(clear: boolean) {
    controller.abort();
    clearInterval(minute);
    clearInterval(map);
    for (const item of [...regular, devices]) item.reset(clear);
  }
  function restart() {
    if (!session.value || paused.value) return;
    controller = new AbortController();
    const owner = controller;
    const refresh = () => {
      if (!owner.signal.aborted) for (const item of regular) item.state.refresh();
    };
    const locate = () => { if (!owner.signal.aborted) devices.state.refresh(); };
    refresh();
    locate();
    minute = setInterval(refresh, 60_000);
    map = setInterval(locate, 120_000);
  }
  // 同步失效阻止旧回包，合并同一轮 Pinia 变更后再读新上下文。
  const revision = ref(0);
  function invalidate(clear: boolean) { stop(clear); revision.value++; }
  watch([session, () => s.user.epoch, () => s.user.token, () => s.user.user?.userId,
    () => s.user.roles, () => s.user.permissions], () => invalidate(true), { deep: true, flush: 'sync' });
  watch([paused, () => s.preferences.language], () => invalidate(false), { flush: 'sync' });
  watch(revision, restart, { flush: 'post' });
  function start() { active.value = true; }
  function leave() { active.value = false; stop(true); }
  onMounted(start);
  onActivated(start);
  onDeactivated(leave);
  onBeforeUnmount(leave);
  return { session, paused, readings: {
    statistics: statistics.state, devices: devices.state, server: server.state,
    stats: stats.state, metrics: metrics.state, monitor: monitor.state, alerts: alerts.state,
  } };
}
export type Readings = ReturnType<typeof useScreen>['readings'];
