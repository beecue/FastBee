import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createDeviceuserApi(http:HttpClient){

// 查询设备用户列表
function listDeviceUser(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/deviceUser/list',
    method: 'get',
    params: query,
  });
}

// 查询设备用户详细
function getDeviceUser(deviceId: Id, userId: Id) {
  return http.request<AdminReply>({
    url: '/iot/deviceUser/' + deviceId + '/' + userId,
    method: 'get',
  });
}

// 查询用户
function shareUser(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/deviceUser/shareUser',
    method: 'get',
    params: query,
  });
}

// 新增设备用户
function addDeviceUser(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/deviceUser',
    method: 'post',
    data: data,
  });
}

// 新增多个设备用户
function addDeviceUsers(data: Entity[]) {
  return http.request<AdminReply>({
    url: '/iot/deviceUser/addDeviceUsers',
    method: 'post',
    data: data,
  });
}

// 修改设备用户
function updateDeviceUser(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/deviceUser',
    method: 'put',
    data: data,
  });
}

// 删除设备用户
function delDeviceUser(device: Entity) {
  return http.request<AdminReply>({
    url: '/iot/deviceUser',
    method: 'delete',
    data: device,
  });
}

return {listDeviceUser,getDeviceUser,shareUser,addDeviceUser,addDeviceUsers,updateDeviceUser,delDeviceUser};
}
