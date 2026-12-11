import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createNettyApi(http:HttpClient){

// 集群下所有客户端列表
function listNettyMqttClient(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/mqtt/clients',
    method: 'get',
    params: query
  })
}

function clientOut(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/mqtt/client/out',
    method: 'get',
    params: query
  })
}


function getNettyMqttStats() {
  return http.request<AdminReply>({
    url: '/bashBoard/stats',
    method: 'get',
  })
}


function statisticNettyMqtt(query: Entity) {
  return http.request<AdminReply>({
    url: '/bashBoard/metrics',
    method: 'get',
    params: query
  })
}


return {listNettyMqttClient,clientOut,getNettyMqttStats,statisticNettyMqtt};
}
