import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemUserApi(http: HttpClient) {
  function listUser(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/user/list',
    method: 'get',
    params: query
  })
}
  function getUser(userId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/user/' + (userId ?? ''),
    method: 'get'
  })
}
  function addUser(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/user',
    method: 'post',
    data: data
  })
}
  function updateUser(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/user',
    method: 'put',
    data: data
  })
}
  function delUser(userId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/user/' + userId,
    method: 'delete'
  })
}
  function resetUserPwd(userId: Id | Id[] | undefined, password: string) {
  const data = {
    userId,
    password
  }
  return http.request<AdminReply>({
    url: '/system/user/resetPwd',
    method: 'put',
    data: data
  })
}
  function changeUserStatus(userId: Id | Id[] | undefined, status: string) {
  const data = {
    userId,
    status
  }
  return http.request<AdminReply>({
    url: '/system/user/changeStatus',
    method: 'put',
    data: data
  })
}
  function getLoginParam() {
  return http.request<AdminReply>({
    url: '/wechat/getWxBindQr',
    method: 'get',
  });
}
  function secureBind(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/wechat/cancelBind',
    method: 'post',
   data:data
  })
}
  function getUserProfile() {
  return http.request<AdminReply>({
    url: '/system/user/profile',
    method: 'get'
  })
}
  function updateUserProfile(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/user/profile',
    method: 'put',
    data: data
  })
}
  function updateUserPwd(data: Entity | FormData) {
  
  return http.request<AdminReply>({
    url: '/system/user/profile/updatePwd',
    method: 'put',
    data: data
  })
}
  function uploadAvatar(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/user/profile/avatar',
    method: 'post',
    data: data
  })
}
  function getAuthRole(userId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/user/authRole/' + userId,
    method: 'get'
  })
}
  function updateAuthRole(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/user/authRole',
    method: 'put',
    params: data
  })
}
  function deptTreeSelect() {
  return http.request<AdminReply>({
    url: '/system/user/deptTree',
    method: 'get'
  })
}
  return { listUser, getUser, addUser, updateUser, delUser, resetUserPwd, changeUserStatus, getLoginParam, secureBind, getUserProfile, updateUserProfile, updateUserPwd, uploadAvatar, getAuthRole, updateAuthRole, deptTreeSelect };
}
