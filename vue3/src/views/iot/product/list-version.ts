import { shallowReactive } from 'vue';
import type { Services } from '../../../core/services';

// 同一应用中，多个缓存列表各自记录已读版本，不跨登录实例共享产品数据。
const versions = shallowReactive(new WeakMap<Services, number>());

export function productListVersion(services: Services) {
  return versions.get(services) ?? 0;
}

export function markProductListChanged(services: Services) {
  versions.set(services, productListVersion(services) + 1);
}
