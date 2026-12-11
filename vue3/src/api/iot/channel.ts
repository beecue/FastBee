import type {HttpClient} from '../../utils/request';
import type {AdminReply,Entity} from '../../types/admin';
import type {Id} from '../../types';
/** 保留旧开源方法、路径及载荷；播放和校验的GET仍有业务副作用。 */
export function createChannelApi(http:HttpClient){
function listChannel(query:Entity) {
  return http.request<AdminReply>({
    url: '/sip/channel/list',
    method: 'get',
    params: query
  })
}
function getChannel(channelId:Id) {
  return http.request<AdminReply>({
    url: '/sip/channel/' + channelId,
    method: 'get'
  })
}
function addChannel(createNum:number,data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/channel/' + createNum,
    method: 'post',
    data: data
  })
}
function updateChannel(data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/channel',
    method: 'put',
    data: data
  })
}
function delChannel(channelId:Id) {
  return http.request<AdminReply>({
    url: '/sip/channel/' + channelId,
    method: 'delete'
  })
}
function startPlay(deviceId:Id,channelId:Id) {
  return http.request<AdminReply>({
    url: '/sip/player/play/' + deviceId + "/" + channelId,
    method: 'get'
  })
}
function getStreaminfo(deviceId:Id,channelId:Id) {
  return http.request<AdminReply>({
    url: '/sip/player/playstream/' + deviceId + "/" + channelId,
    method: 'get'
  })
}
function closeStream(deviceId:Id,channelId:Id,streamId:Id) {
  return http.request<AdminReply>({
    url: '/sip/player/closeStream/' + deviceId  + "/" + channelId + "/" + streamId,
    method: 'get'
  })
}
return {listChannel,getChannel,addChannel,updateChannel,delChannel,startPlay,getStreaminfo,closeStream};
}
