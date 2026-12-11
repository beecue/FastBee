import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createPlatformApi(http:HttpClient){

// 查询第三方登录平台控制列表
function listPlatform(query: Entity) {
  return http.request<AdminReply>({
    url: '/iot/platform/list',
    method: 'get',
    params: query
  })
}

// 查询第三方登录平台控制详细
function getPlatform(socialPlatformId: Id) {
  return http.request<AdminReply>({
    url: '/iot/platform/' + socialPlatformId,
    method: 'get'
  })
}

// 新增第三方登录平台控制
function addPlatform(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/platform',
    method: 'post',
    data: data
  })
}

// 修改第三方登录平台控制
function updatePlatform(data: Entity) {
  return http.request<AdminReply>({
    url: '/iot/platform',
    method: 'put',
    data: data
  })
}

// 删除第三方登录平台控制
function delPlatform(socialPlatformId: Id) {
  return http.request<AdminReply>({
    url: '/iot/platform/' + socialPlatformId,
    method: 'delete'
  })
}

//解除绑定
function unbind(socialUserId: Id){
  return http.request<AdminReply>({
    url: '/iot/social/unbind/' + socialUserId,
    method: 'get'
  })
}

//绑定跳转
function bind(platform: Id){
  return http.request<AdminReply>({
    url: '/iot/social/bind/' + platform,
    method: 'get'
  })
}

//绑定
function bindUser(bindId: Id){
  return http.request<AdminReply>({
    url: '/iot/social/bindId/' + bindId,
    method: 'get'
  })
}

return {listPlatform,getPlatform,addPlatform,updatePlatform,delPlatform,unbind,bind,bindUser};
}
