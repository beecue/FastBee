import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createNewsCategoryApi(http:HttpClient){

// 查询新闻分类列表
function listNewsCategory(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/newsCategory/list',
    method: 'get',
    params: query
  })
}

// 查询产品简短分类列表
function listShortNewsCategory() {
  return http.request<AdminReply>({
    url: '/iot/newsCategory/newsCategoryShortList',
    method: 'get',
  })
}

// 查询新闻分类详细
function getNewsCategory(categoryId: Id) {
  return http.request<AdminReply>({
    url: '/iot/newsCategory/' + categoryId,
    method: 'get'
  })
}

// 新增新闻分类
function addNewsCategory(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/newsCategory',
    method: 'post',
    data: data
  })
}

// 修改新闻分类
function updateNewsCategory(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/newsCategory',
    method: 'put',
    data: data
  })
}

// 删除新闻分类
function delNewsCategory(categoryId: Id) {
  return http.request<AdminReply>({
    url: '/iot/newsCategory/' + categoryId,
    method: 'delete'
  })
}

return {listNewsCategory,listShortNewsCategory,getNewsCategory,addNewsCategory,updateNewsCategory,delNewsCategory};
}
