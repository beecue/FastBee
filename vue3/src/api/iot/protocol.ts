import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createProtocolApi(http:HttpClient){

// 查询协议列表
function listProtocol(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/protocol/list',
    method: 'get',
    params: query
  })
}

// 查询协议详细
function getProtocol(id: Id) {
  return http.request<AdminReply>({
    url: '/iot/protocol/' + id,
    method: 'get'
  })
}

// 新增协议
function addProtocol(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/protocol',
    method: 'post',
    data: data
  })
}

// 修改协议
function updateProtocol(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/protocol',
    method: 'put',
    data: data
  })
}

// 删除协议
function delProtocol(id: Id) {
  return http.request<AdminReply>({
    url: '/iot/protocol/' + id,
    method: 'delete'
  })
}

return {listProtocol,getProtocol,addProtocol,updateProtocol,delProtocol};
}
