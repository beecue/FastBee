import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createFunctionLogApi(http:HttpClient){

// 查询设备服务下发日志列表
function listLog(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/log/list',
    method: 'get',
    params: query
  })
}

// 查询设备服务下发日志详细
function getLog(id: Id) {
  return http.request<AdminReply>({
    url: '/iot/log/' + id,
    method: 'get'
  })
}

// 新增设备服务下发日志
function addLog(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/log',
    method: 'post',
    data: data
  })
}

// 修改设备服务下发日志
function updateLog(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/log',
    method: 'put',
    data: data
  })
}

// 删除设备服务下发日志
function delLog(id: Id) {
  return http.request<AdminReply>({
    url: '/iot/log/' + id,
    method: 'delete'
  })
}

return {listLog,getLog,addLog,updateLog,delLog};
}
