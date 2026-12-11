import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemNoticeApi(http: HttpClient) {
  function listNotice(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/notice/list',
    method: 'get',
    params: query
  })
}
  function getNotice(noticeId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/notice/' + noticeId,
    method: 'get'
  })
}
  function addNotice(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/notice',
    method: 'post',
    data: data
  })
}
  function updateNotice(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/notice',
    method: 'put',
    data: data
  })
}
  function delNotice(noticeId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/notice/' + noticeId,
    method: 'delete'
  })
}
  return { listNotice, getNotice, addNotice, updateNotice, delNotice };
}
