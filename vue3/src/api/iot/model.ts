import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createModelApi(http:HttpClient){

// 查询物模型列表
function listModel(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/model/list',
    method: 'get',
    params: query,
  });
}

// 查询物模型详细
function getModel(modelId: Id) {
  return http.request<AdminReply>({
    url: '/iot/model/' + modelId,
    method: 'get',
  });
}

// 查询物模型对应分享设备用户权限列表
function permListModel(productId: Id) {
  return http.request<AdminReply>({
    url: '/iot/model/permList/' + productId,
    method: 'get',
  });
}

// 新增物模型
function addModel(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/model',
    method: 'post',
    data: data,
  });
}

// 导入通用物模型
function importModel(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/model/import',
    method: 'post',
    data: data,
  });
}

// 修改物模型
function updateModel(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/model',
    method: 'put',
    data: data,
  });
}

// 删除物模型
function delModel(modelId: Id) {
  return http.request<AdminReply>({
    url: '/iot/model/' + modelId,
    method: 'delete',
  });
}

// 根据产品ID获取缓存的物模型
function cacheJsonThingsModel(productId: Id) {
  return http.request<AdminReply>({
    url: '/iot/model/cache/' + productId,
    method: 'get',
  });
}

// 同步采集点模板到产品物模型
function synchron(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/model/synchron',
    method: 'post',
    data: data,
  });
}

return {listModel,getModel,permListModel,addModel,importModel,updateModel,delModel,cacheJsonThingsModel,synchron};
}
