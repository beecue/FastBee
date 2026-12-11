import type { Services } from './services';
import type { DeviceStatistics, DeviceSummary, Notice, ServerInfo } from '../types';
import { hasAnyPermission, hasAnyRole } from '../utils/security';
import { loadResource, resource } from './resources';
export function createDashboard(s: Services) {
  const statistics = resource<DeviceStatistics>(), devices = resource<DeviceSummary[]>(), notices = resource<Notice[]>(), server = resource<ServerInfo>();
  let active = true;
  const epoch = s.user.epoch, current = () => active && epoch === s.user.epoch && !s.user.needChangePwd && !!s.user.token;
  const allowed = (permission: string) => hasAnyPermission(s.user.permissions, [permission]);
  const loadStatistics = () => loadResource(statistics, async () => (await s.api.statistics()).data ?? {}, allowed('iot:device:query'), value => Object.keys(value).length === 0, current);
  const loadDevices = () => loadResource(devices, async () => (await s.api.devices()).rows ?? [], allowed('iot:device:list'), value => !value.length, current);
  const loadNotices = () => loadResource(notices, async () => (await s.api.notices()).rows ?? [], allowed('system:notice:list'), value => !value.length, current);
  const loadServer = () => loadResource(server, async () => (await s.api.server()).data ?? {}, hasAnyRole(s.user.roles, ['admin']) && allowed('monitor:server:list'), value => Object.keys(value).length === 0, current);
  const load = () => Promise.all([loadStatistics(),loadDevices(),loadNotices(),loadServer()]);
  return { statistics, devices, notices, server, load, loadStatistics, loadDevices, loadNotices, loadServer, dispose: () => { active = false; } };
}
