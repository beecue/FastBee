import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createMonitorOnlineApi(http: HttpClient) {
  function list(query: Entity) {
  return http.request<AdminReply>({
    url: '/monitor/online/list',
    method: 'get',
    params: query
  })
}
  function forceLogout(tokenId: string) {
  return http.request<AdminReply>({
    url: '/monitor/online/' + tokenId,
    method: 'delete'
  })
}
  return { list, forceLogout };
}
