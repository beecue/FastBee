import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemConfigApi(http: HttpClient) {
  function listConfig(query: Entity) {
  return http.request<AdminReply>({
    url: '/system/config/list',
    method: 'get',
    params: query
  })
}
  function getConfig(configId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/config/' + configId,
    method: 'get'
  })
}
  function getConfigKey(configKey: string) {
  return http.request<AdminReply>({
    url: '/system/config/configKey/' + configKey,
    method: 'get'
  })
}
  function addConfig(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/config',
    method: 'post',
    data: data
  })
}
  function updateConfig(data: Entity | FormData) {
  return http.request<AdminReply>({
    url: '/system/config',
    method: 'put',
    data: data
  })
}
  function delConfig(configId: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    url: '/system/config/' + configId,
    method: 'delete'
  })
}
  function refreshCache() {
  return http.request<AdminReply>({
    url: '/system/config/refreshCache',
    method: 'delete'
  })
}
  return { listConfig, getConfig, getConfigKey, addConfig, updateConfig, delConfig, refreshCache };
}
