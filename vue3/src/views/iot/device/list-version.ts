import { shallowReactive } from 'vue';
import type { Services } from '../../../core/services';

// 按应用隔离。活动列表可感知保存结果，停用的列表在恢复时比较版本。
const versions = shallowReactive(new WeakMap<Services, number>());

export function deviceListVersion(services: Services) {
  return versions.get(services) ?? 0;
}

export function markDeviceListChanged(services: Services) {
  versions.set(services, deviceListVersion(services) + 1);
}
