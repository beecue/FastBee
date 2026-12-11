import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createMonitorCacheApi(http: HttpClient) {
  function getCache() {
  return http.request<AdminReply>({
    url: '/monitor/cache',
    method: 'get'
  })
}
  function listCacheName() {
  return http.request<AdminReply>({
    url: '/monitor/cache/getNames',
    method: 'get'
  })
}
  function listCacheKey(cacheName: string) {
  return http.request<AdminReply>({
    url: '/monitor/cache/getKeys/' + cacheName,
    method: 'get'
  })
}
  function getCacheValue(cacheName: string, cacheKey: string) {
  return http.request<AdminReply>({
    url: '/monitor/cache/getValue/' + cacheName + '/' + cacheKey,
    method: 'get'
  })
}
  function clearCacheName(cacheName: string) {
  return http.request<AdminReply>({
    url: '/monitor/cache/clearCacheName/' + cacheName,
    method: 'delete'
  })
}
  function clearCacheKey(cacheKey: string) {
  return http.request<AdminReply>({
    url: '/monitor/cache/clearCacheKey/' + cacheKey,
    method: 'delete'
  })
}
  function clearCacheAll() {
  return http.request<AdminReply>({
    url: '/monitor/cache/clearCacheAll',
    method: 'delete'
  })
}
  return { getCache, listCacheName, listCacheKey, getCacheValue, clearCacheName, clearCacheKey, clearCacheAll };
}
