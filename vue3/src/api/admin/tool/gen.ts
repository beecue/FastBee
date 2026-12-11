import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createToolGenApi(http: HttpClient) {
  function listTable(query: Entity) {
  return http.request<AdminReply>({
    url: '/tool/gen/list',
    method: 'get',
    params: query
  })
}
  function listDbTable(query: Entity) {
  return http.request<AdminReply>({
    url: '/tool/gen/db/list',
    method: 'get',
    params: query
  })
}
  function getGenTable(tableId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/tool/gen/' + tableId,
    method: 'get'
  })
}
  function updateGenTable(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/tool/gen',
    method: 'put',
    data: data
  })
}
  function importTable(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/tool/gen/importTable',
    method: 'post',
    params: data
  })
}
  function previewTable(tableId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/tool/gen/preview/' + tableId,
    method: 'get'
  })
}
  function delTable(tableId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/tool/gen/' + tableId,
    method: 'delete'
  })
}
  function genCode(tableName: string) {
  return http.request<AdminReply>({
    url: '/tool/gen/genCode/' + tableName,
    method: 'get'
  })
}
  function synchDb(tableName: string) {
  return http.request<AdminReply>({
    url: '/tool/gen/synchDb/' + tableName,
    method: 'get'
  })
}
  function listDataSource() {
  return http.request<AdminReply>({
      url: '/tool/gen/getDataNames',
      method: 'get',
  });
}
  return { listTable, listDbTable, getGenTable, updateGenTable, importTable, previewTable, delTable, genCode, synchDb, listDataSource };
}
