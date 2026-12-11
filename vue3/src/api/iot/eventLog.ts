import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createEventLogApi(http:HttpClient){


// 查询事件日志列表
function listEventLog(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/event/list',
    method: 'get',
    params: query
  })
}

// 查询事件日志详细
function getEventLog(logId: Id) {
  return http.request<AdminReply>({
    url: '/iot/event/' + logId,
    method: 'get'
  })
}

// 新增事件日志
function addEventLog(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/event',
    method: 'post',
    data: data
  })
}

// 修改事件日志
function updateEventLog(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/event',
    method: 'put',
    data: data
  })
}

// 删除事件日志
function delLog(logId: Id) {
  return http.request<AdminReply>({
    url: '/iot/event/' + logId,
    method: 'delete'
  })
}

return {listEventLog,getEventLog,addEventLog,updateEventLog,delLog};
}
