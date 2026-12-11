import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createTemplateApi(http:HttpClient){

// 查询通用物模型列表
function listTemplate(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/template/list',
    method: 'get',
    params: query
  })
}

// 查询通用物模型详细
function getTemplate(templateId: Id) {
  return http.request<AdminReply>({
    url: '/iot/template/' + templateId,
    method: 'get'
  })
}

// 新增通用物模型
function addTemplate(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/template',
    method: 'post',
    data: data
  })
}

// 修改通用物模型
function updateTemplate(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/template',
    method: 'put',
    data: data
  })
}

// 删除通用物模型
function delTemplate(templateId: Id) {
  return http.request<AdminReply>({
    url: '/iot/template/' + templateId,
    method: 'delete'
  })
}

// 查询通用物模型详细
function getAllPoints(params: Entity) {
  return http.request<AdminReply>({
    url: '/iot/template/getPoints',
    method: 'get',
    params: params,
  })
}

return {listTemplate,getTemplate,addTemplate,updateTemplate,delTemplate,getAllPoints};
}
