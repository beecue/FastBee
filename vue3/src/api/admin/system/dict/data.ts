import type { HttpClient } from '../../../../utils/request';
import type { Id } from '../../../../types';
import type { AdminReply, Entity } from '../../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemDictDataApi(http: HttpClient) {
  function listData(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/dict/data/list',
    method: 'get',
    params: query
  })
}
  function getData(dictCode: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/dict/data/' + dictCode,
    method: 'get'
  })
}
  function getDicts(dictType: string) {
  return http.request<AdminReply>({
    url: '/system/dict/data/type/' + dictType,
    method: 'get'
  })
}
  function addData(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/dict/data',
    method: 'post',
    data: data
  })
}
  function updateData(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/dict/data',
    method: 'put',
    data: data
  })
}
  function delData(dictCode: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/dict/data/' + dictCode,
    method: 'delete'
  })
}
  return { listData, getData, getDicts, addData, updateData, delData };
}
