import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createClientDetailsApi(http:HttpClient){

// 查询云云对接列表
function listClientDetails(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/clientDetails/list',
    method: 'get',
    params: query
  })
}

// 查询云云对接详细
function getClientDetails(clientId: Id) {
  return http.request<AdminReply>({
    url: '/iot/clientDetails/' + clientId,
    method: 'get'
  })
}

// 新增云云对接
function addClientDetails(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/clientDetails',
    method: 'post',
    data: data
  })
}

// 修改云云对接
function updateClientDetails(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/clientDetails',
    method: 'put',
    data: data
  })
}

// 删除云云对接
function delClientDetails(clientId: Id) {
  return http.request<AdminReply>({
    url: '/iot/clientDetails/' + clientId,
    method: 'delete'
  })
}

return {listClientDetails,getClientDetails,addClientDetails,updateClientDetails,delClientDetails};
}
