import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createMonitorJobLogApi(http: HttpClient) {
  function listJobLog(query: Entity) {
  return http.request<AdminReply>({
    url: '/monitor/jobLog/list',
    method: 'get',
    params: query
  })
}
  function delJobLog(jobLogId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/monitor/jobLog/' + jobLogId,
    method: 'delete'
  })
}
  function cleanJobLog() {
  return http.request<AdminReply>({
    url: '/monitor/jobLog/clean',
    method: 'delete'
  })
}
  return { listJobLog, delJobLog, cleanJobLog };
}
