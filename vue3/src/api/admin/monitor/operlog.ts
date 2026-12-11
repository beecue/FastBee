import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createMonitorOperlogApi(http: HttpClient) {
  function list(query: Entity) {
  return http.request<AdminReply>({
    url: '/monitor/operlog/list',
    method: 'get',
    params: query
  })
}
  function delOperlog(operId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/monitor/operlog/' + operId,
    method: 'delete'
  })
}
  function cleanOperlog() {
  return http.request<AdminReply>({
    url: '/monitor/operlog/clean',
    method: 'delete'
  })
}
  return { list, delOperlog, cleanOperlog };
}
