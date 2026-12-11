import type { HttpClient } from '../../../../utils/request';
import type { Id } from '../../../../types';
import type { AdminReply, Entity } from '../../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemDictTypeApi(http: HttpClient) {
  function listType(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/dict/type/list',
    method: 'get',
    params: query
  })
}
  function getType(dictId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/dict/type/' + dictId,
    method: 'get'
  })
}
  function addType(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/dict/type',
    method: 'post',
    data: data
  })
}
  function updateType(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/dict/type',
    method: 'put',
    data: data
  })
}
  function delType(dictId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/dict/type/' + dictId,
    method: 'delete'
  })
}
  function refreshCache() {
  return http.request<AdminReply>({
    url: '/system/dict/type/refreshCache',
    method: 'delete'
  })
}
  function optionselect() {
  return http.request<AdminReply>({
    url: '/system/dict/type/optionselect',
    method: 'get'
  })
}
  return { listType, getType, addType, updateType, delType, refreshCache, optionselect };
}
