import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createMonitorServerApi(http: HttpClient) {
  function getServer() {
  return http.request<AdminReply>({
    url: '/monitor/server',
    method: 'get'
  })
}
  return { getServer };
}
