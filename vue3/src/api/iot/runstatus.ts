import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createRunstatusApi(http:HttpClient){

//查询设备实时数据
function runStatus(params: Entity) {
  return http.request<AdminReply>({
    url: '/iot/runtime/runState',
    method: 'get',
    params: params,
  })
}


//查询设备实时数据
function serviceInvoke(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/runtime/service/invoke',
    method: 'post',
    data: data,
  })
}

//查询设备服务下发日志
function funcLog(params: Entity) {
  return http.request<AdminReply>({
    url: '/iot/runtime/funcLog',
    method: 'get',
    params: params,
  })
}

return {runStatus,serviceInvoke,funcLog};
}
