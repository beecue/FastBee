import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createAuthorizeApi(http:HttpClient){

// 查询产品授权码列表
function listAuthorize(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/authorize/list',
    method: 'get',
    params: query
  })
}

// 查询产品授权码详细
function getAuthorize(authorizeId: Id) {
  return http.request<AdminReply>({
    url: '/iot/authorize/' + authorizeId,
    method: 'get'
  })
}

// 新增产品授权码
function addAuthorize(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/authorize',
    method: 'post',
    data: data
  })
}

//根据数量批量新增产品授权码
function addProductAuthorizeByNum(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/authorize/addProductAuthorizeByNum',
    method: 'post',
    data: data
  })
}
// 修改产品授权码
function updateAuthorize(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/authorize',
    method: 'put',
    data: data
  })
}

// 删除产品授权码
function delAuthorize(authorizeId: Id) {
  return http.request<AdminReply>({
    url: '/iot/authorize/' + authorizeId,
    method: 'delete'
  })
}

return {listAuthorize,getAuthorize,addAuthorize,addProductAuthorizeByNum,updateAuthorize,delAuthorize};
}
