import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemMenuApi(http: HttpClient) {
  function listMenu(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/menu/list',
    method: 'get',
    params: query
  })
}
  function getMenu(menuId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/menu/' + menuId,
    method: 'get'
  })
}
  function treeselect() {
  return http.request<AdminReply>({
    url: '/system/menu/treeselect',
    method: 'get'
  })
}
  function roleMenuTreeselect(roleId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/menu/roleMenuTreeselect/' + roleId,
    method: 'get'
  })
}
  function addMenu(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/menu',
    method: 'post',
    data: data
  })
}
  function updateMenu(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/menu',
    method: 'put',
    data: data
  })
}
  function delMenu(menuId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/menu/' + menuId,
    method: 'delete'
  })
}
  return { listMenu, getMenu, treeselect, roleMenuTreeselect, addMenu, updateMenu, delMenu };
}
