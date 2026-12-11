import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createProductApi(http:HttpClient){

// 查询产品列表
function listProduct(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/product/list',
    method: 'get',
    params: query
  })
}

function listProductOptions(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/product/options',
    method: 'get',
    params: query
  })
}

// 查询产品列表
function listShortProduct() {
  return http.request<AdminReply>({
    url: '/iot/product/shortList',
    method: 'get',
  })
}

// 查询产品详细
function getProduct(productId: Id) {
  return http.request<AdminReply>({
    url: '/iot/product/' + productId,
    method: 'get'
  })
}

// 新增产品
function addProduct(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/product',
    method: 'post',
    data: data
  })
}

// 修改产品
function updateProduct(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/product',
    method: 'put',
    data: data
  })
}

// 获取产品下设备的数量
function deviceCount(productId: Id) {
  return http.request<AdminReply>({
    url: '/iot/product/deviceCount/' + productId,
    method: 'get'
  })
}

// 更新产品状态
function changeProductStatus(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/product/status',
    method: 'put',
    data:data
  })
}

// 删除产品
function delProduct(productId: Id) {
  return http.request<AdminReply>({
    url: '/iot/product/' + productId,
    method: 'delete'
  })
}

// 根据采集点模板id查询所有产品
function selectByTempleId(params: Entity) {
  return http.request<AdminReply>({
    url: '/iot/product/queryByTemplateId',
    method: 'get',
    params: params
  })
}

return {listProduct,listProductOptions,listShortProduct,getProduct,addProduct,updateProduct,deviceCount,changeProductStatus,delProduct,selectByTempleId};
}
