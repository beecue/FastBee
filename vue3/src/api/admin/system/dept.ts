import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemDeptApi(http: HttpClient) {
  function listDept(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/dept/list',
    method: 'get',
    params: query
  })
}
  function listDeptExcludeChild(deptId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/dept/list/exclude/' + deptId,
    method: 'get'
  })
}
  function getDept(deptId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/dept/' + deptId,
    method: 'get'
  })
}
  function addDept(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/dept',
    method: 'post',
    data: data
  })
}
  function updateDept(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/dept',
    method: 'put',
    data: data
  })
}
  function delDept(deptId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/dept/' + deptId,
    method: 'delete'
  })
}
  return { listDept, listDeptExcludeChild, getDept, addDept, updateDept, delDept };
}
