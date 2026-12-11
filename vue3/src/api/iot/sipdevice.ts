import type {HttpClient} from '../../utils/request';
import type {AdminReply,Entity} from '../../types/admin';
import type {Id} from '../../types';
/** 保留旧开源方法、路径及载荷；播放和校验的GET仍有业务副作用。 */
export function createSipdeviceApi(http:HttpClient){
function listSipDevice(query:Entity) {
  return http.request<AdminReply>({
    url: '/sip/device/list',
    method: 'get',
    params: query
  })
}
function listSipDeviceChannel(deviceId:Id) {
  return http.request<AdminReply>({
    url: '/sip/device/listchannel/'+ deviceId,
    method: 'get'
  })
}
function getSipDevice(deviceId:Id) {
  return http.request<AdminReply>({
    url: '/sip/device/' + deviceId,
    method: 'get'
  })
}
function addSipDevice(data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/device',
    method: 'post',
    data: data
  })
}
function updateSipDevice(data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/device',
    method: 'put',
    data: data
  })
}
function delSipDevice(deviceId:Id) {
  return http.request<AdminReply>({
    url: '/sip/device/' + deviceId,
    method: 'delete'
  })
}
function delSipDeviceBySipId(sipId:Id) {
  return http.request<AdminReply>({
    url: '/sip/device/sipid/' + sipId,
    method: 'delete'
  })
}
function ptzdirection(deviceId:Id,channelId:Id,data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/ptz/direction/'+ deviceId + "/" + channelId,
    method: 'post',
    data: data
  })
}
function ptzscale(deviceId:Id,channelId:Id,data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/ptz/scale/'+ deviceId + "/" + channelId,
    method: 'post',
    data: data
  })
}
return {listSipDevice,listSipDeviceChannel,getSipDevice,addSipDevice,updateSipDevice,delSipDevice,delSipDeviceBySipId,ptzdirection,ptzscale};
}
