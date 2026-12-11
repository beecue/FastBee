import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemRoleApi(http: HttpClient) {
  function listRole(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/role/list',
    method: 'get',
    params: query
  })
}
  function getRole(roleId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/role/' + roleId,
    method: 'get'
  })
}
  function addRole(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/role',
    method: 'post',
    data: data
  })
}
  function updateRole(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/role',
    method: 'put',
    data: data
  })
}
  function dataScope(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/role/dataScope',
    method: 'put',
    data: data
  })
}
  function changeRoleStatus(roleId: Id | Id[] | undefined, status: string) {
  const data = {
    roleId,
    status
  }
  return http.request<AdminReply>({
    url: '/system/role/changeStatus',
    method: 'put',
    data: data
  })
}
  function delRole(roleId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/role/' + roleId,
    method: 'delete'
  })
}
  function allocatedUserList(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/role/authUser/allocatedList',
    method: 'get',
    params: query
  })
}
  function unallocatedUserList(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/role/authUser/unallocatedList',
    method: 'get',
    params: query
  })
}
  function authUserCancel(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/role/authUser/cancel',
    method: 'put',
    data: data
  })
}
  function authUserCancelAll(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/role/authUser/cancelAll',
    method: 'put',
    params: data
  })
}
  function authUserSelectAll(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/role/authUser/selectAll',
    method: 'put',
    params: data
  })
}
  function deptTreeSelect(roleId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/role/deptTree/' + roleId,
    method: 'get'
  })
}
  return { listRole, getRole, addRole, updateRole, dataScope, changeRoleStatus, delRole, allocatedUserList, unallocatedUserList, authUserCancel, authUserCancelAll, authUserSelectAll, deptTreeSelect };
}
