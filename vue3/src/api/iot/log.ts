import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createLogApi(http:HttpClient){

// 查询设备日志列表
function listLog(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/log/list',
    method: 'get',
    params: query
  })
}

// 查询设备日志详细
function getLog(deviceLogId: Id) {
  return http.request<AdminReply>({
    url: '/iot/log/' + deviceLogId,
    method: 'get'
  })
}

// 新增设备日志
function addLog(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/log',
    method: 'post',
    data: data
  })
}

// 修改设备日志
function updateLog(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/log',
    method: 'put',
    data: data
  })
}

// 删除设备日志
function delLog(deviceLogId: Id) {
  return http.request<AdminReply>({
    url: '/iot/log/' + deviceLogId,
    method: 'delete'
  })
}

return {listLog,getLog,addLog,updateLog,delLog};
}
