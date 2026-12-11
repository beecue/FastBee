import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createMonitorLogininforApi(http: HttpClient) {
  function list(query: Entity) {
  return http.request<AdminReply>({
    url: '/monitor/logininfor/list',
    method: 'get',
    params: query
  })
}
  function delLogininfor(infoId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/monitor/logininfor/' + infoId,
    method: 'delete'
  })
}
  function unlockLogininfor(userName: string) {
  return http.request<AdminReply>({
    url: '/monitor/logininfor/unlock/' + userName,
    method: 'get'
  })
}
  function cleanLogininfor() {
  return http.request<AdminReply>({
    url: '/monitor/logininfor/clean',
    method: 'delete'
  })
}
  return { list, delLogininfor, unlockLogininfor, cleanLogininfor };
}
