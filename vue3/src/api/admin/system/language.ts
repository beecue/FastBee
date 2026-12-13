import type { HttpClient } from '../../../utils/request';
import type { Id } from '../../../types';
import type { AdminReply, Entity } from '../../../types/admin';
/** 沿用开源原路径、方法、查询/载荷及响应；所有请求经当前认证工厂。 */
export function createSystemLanguageApi(http: HttpClient) {
  function listLanguage(query: Entity) {
  return http.request<AdminReply>({
    url: '/app/language/list',
    method: 'get',
    params: query,
  });
}
  function getLanguage(id: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    commonResult: true,
    url: '/app/language/' + id,
    method: 'get',
  });
}
  function addLanguage(data: Entity | FormData) {
  return http.request<AdminReply>({
    commonResult: true,
    url: '/app/language',
    method: 'post',
    data: data,
  });
}
  function updateLanguage(data: Entity | FormData) {
  return http.request<AdminReply>({
    commonResult: true,
    url: '/app/language',
    method: 'put',
    data: data,
  });
}
  function delLanguage(id: Id | Id[] | undefined) {
  return http.request<AdminReply>({
    commonResult: true,
    url: '/app/language/' + id,
    method: 'delete',
  });
}
  function addOrUpdate(data: Entity | FormData, signal?: AbortSignal) {
  return http.request<AdminReply>({
    commonResult: true,
    signal,
    silent: !!signal,
    url: '/app/preferences/addOrUpdate',
    method: 'POST',
    headers: {
      repeatSubmit: false,
    },
    data: data,
  });
}
  function exportTranslate(type: string, isSource: boolean, productId: Id | null = null) {
  let url = `/system/translate/export?type=${type}&isSource=${isSource}`;
  if (productId) {
    url += `&productId=${productId}`;
  }
  return http.request<Blob>({
    url,
    method: 'post',
    data: {},
    responseType: 'blob',
  });
}
  function importTranslate(data: Entity | FormData, type: string, productId: Id | null = '') {
  let url = `/system/translate/import?type=${type}`;
  if (productId) {
    url += `&productId=${productId}`;
  }
  return http.request<AdminReply>({
    url,
    method: 'post',
    data: data,
  });
}
  return { listLanguage, getLanguage, addLanguage, updateLanguage, delLanguage, addOrUpdate, exportTranslate, importTranslate };
}
