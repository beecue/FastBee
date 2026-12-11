import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemPostApi(http: HttpClient) {
  function listPost(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/post/list',
    method: 'get',
    params: query
  })
}
  function getPost(postId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/post/' + postId,
    method: 'get'
  })
}
  function addPost(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/post',
    method: 'post',
    data: data
  })
}
  function updatePost(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/post',
    method: 'put',
    data: data
  })
}
  function delPost(postId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/post/' + postId,
    method: 'delete'
  })
}
  return { listPost, getPost, addPost, updatePost, delPost };
}
