import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createMonitorJobApi(http: HttpClient) {
  function listJob(query: Entity) {
  return http.request<AdminReply>({
    url: '/monitor/job/list',
    method: 'get',
    params: query
  })
}
  function getJob(jobId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/monitor/job/' + jobId,
    method: 'get'
  })
}
  function addJob(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/monitor/job',
    method: 'post',
    data: data
  })
}
  function updateJob(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/monitor/job',
    method: 'put',
    data: data
  })
}
  function delJob(jobId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/monitor/job/' + jobId,
    method: 'delete'
  })
}
  function changeJobStatus(jobId: Id | Id[] | undefined, status: string) {
  const data = {
    jobId,
    status
  }
  return http.request<AdminReply>({
    url: '/monitor/job/changeStatus',
    method: 'put',
    data: data
  })
}
  function runJob(jobId: Id | Id[] | undefined, jobGroup: Id | Id[] | undefined) {
  const data = {
    jobId,
    jobGroup
  }
  return http.request<AdminReply>({
    url: '/monitor/job/run',
    method: 'put',
    data: data
  })
}
  return { listJob, getJob, addJob, updateJob, delJob, changeJobStatus, runJob };
}
