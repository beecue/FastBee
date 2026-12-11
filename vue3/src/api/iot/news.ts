import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createNewsApi(http:HttpClient){

// 查询新闻资讯列表
function listNews(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/news/list',
    method: 'get',
    params: query
  })
}

// 查询新闻资讯详细
function getNews(newsId: Id) {
  return http.request<AdminReply>({
    url: '/iot/news/' + newsId,
    method: 'get'
  })
}

// 新增新闻资讯
function addNews(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/news',
    method: 'post',
    data: data
  })
}

// 修改新闻资讯
function updateNews(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/news',
    method: 'put',
    data: data
  })
}

// 删除新闻资讯
function delNews(newsId: Id) {
  return http.request<AdminReply>({
    url: '/iot/news/' + newsId,
    method: 'delete'
  })
}

return {listNews,getNews,addNews,updateNews,delNews};
}
