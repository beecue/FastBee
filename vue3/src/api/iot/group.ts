import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createGroupApi(http:HttpClient){

// 查询设备分组列表
function listGroup(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/group/list',
    method: 'get',
    params: query
  })
}

// 查询设备分组详细
function getGroup(groupId: Id) {
  return http.request<AdminReply>({
    url: '/iot/group/' + groupId,
    method: 'get'
  })
}

// 查询分组下的关联设备ID数组
function getDeviceIds(groupId: Id) {
  return http.request<AdminReply>({
    url: '/iot/group/getDeviceIds/' + groupId,
    method: 'get'
  })
}

// 新增设备分组
function addGroup(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/group',
    method: 'post',
    data: data
  })
}

// 修改设备分组
function updateGroup(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/group',
    method: 'put',
    data: data
  })
}

// 更新分组下的设备
function updateDeviceGroups(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/group/updateDeviceGroups',
    method: 'put',
    data: data
  })
}

// 删除设备分组
function delGroup(groupId: Id) {
  return http.request<AdminReply>({
    url: '/iot/group/' + groupId,
    method: 'delete'
  })
}

return {listGroup,getGroup,getDeviceIds,addGroup,updateGroup,updateDeviceGroups,delGroup};
}
