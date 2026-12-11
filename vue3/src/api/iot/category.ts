import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createCategoryApi(http:HttpClient){

// 查询产品分类列表
function listCategory(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/category/list',
    method: 'get',
    params: query
  })
}

// 查询产品简短分类列表
function listShortCategory() {
  return http.request<AdminReply>({
    url: '/iot/category/shortlist',
    method: 'get',
  })
}

// 查询产品分类详细
function getCategory(categoryId: Id) {
  return http.request<AdminReply>({
    url: '/iot/category/' + categoryId,
    method: 'get'
  })
}

// 新增产品分类
function addCategory(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/category',
    method: 'post',
    data: data
  })
}

// 修改产品分类
function updateCategory(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/category',
    method: 'put',
    data: data
  })
}

// 删除产品分类
function delCategory(categoryId: Id) {
  return http.request<AdminReply>({
    url: '/iot/category/' + categoryId,
    method: 'delete'
  })
}

return {listCategory,listShortCategory,getCategory,addCategory,updateCategory,delCategory};
}
