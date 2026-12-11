import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createDeviceJobApi(http:HttpClient){

// 查询定时任务调度列表
function listJob(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/job/list',
    method: 'get',
    params: query
  })
}

// 查询定时任务调度详细
function getJob(jobId: Id) {
  return http.request<AdminReply>({
    url: '/iot/job/' + jobId,
    method: 'get'
  })
}

// 新增定时任务调度
function addJob(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/job',
    method: 'post',
    data: data
  })
}

// 修改定时任务调度
function updateJob(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/job',
    method: 'put',
    data: data
  })
}

// 删除定时任务调度
function delJob(jobId: Id) {
  return http.request<AdminReply>({
    url: '/iot/job/' + jobId,
    method: 'delete'
  })
}

// 任务状态修改
function changeJobStatus(jobId: Id, status: Id) {
  const data = {
    jobId,
    status
  }
  return http.request<AdminReply>({
    url: '/iot/job/changeStatus',
    method: 'put',
    data: data
  })
}


// 定时任务立即执行一次
function runJob(jobId: Id, jobGroup: Id) {
  const data = {
    jobId,
    jobGroup
  }
  return http.request<AdminReply>({
    url: '/iot/job/run',
    method: 'put',
    data: data
  })
}
return {listJob,getJob,addJob,updateJob,delJob,changeJobStatus,runJob};
}
