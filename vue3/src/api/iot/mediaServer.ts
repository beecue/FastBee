import type {HttpClient} from '../../utils/request';
import type {AdminReply,Entity} from '../../types/admin';
import type {Id} from '../../types';
/** 保留旧开源方法、路径及载荷；播放和校验的GET仍有业务副作用。 */
export function createMediaServerApi(http:HttpClient){
function listmediaServer(query:Entity) {
  return http.request<AdminReply>({
    url: '/sip/mediaserver/list',
    method: 'get',
    params: query
  })
}
function getmediaServer() {
  return http.request<AdminReply>({
    url: '/sip/mediaserver/',
    method: 'get'
  })
}
function addmediaServer(data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/mediaserver',
    method: 'post',
    data: data
  })
}
function updatemediaServer(data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/mediaserver',
    method: 'put',
    data: data
  })
}
function delmediaServer(id:Id) {
  return http.request<AdminReply>({
    url: '/sip/mediaserver/' + id,
    method: 'delete'
  })
}
function checkmediaServer(query:Entity) {
  return http.request<AdminReply>({
    url: '/sip/mediaserver/check' ,
    method: 'get',
    params: query
  })
}
return {listmediaServer,getmediaServer,addmediaServer,updatemediaServer,delmediaServer,checkmediaServer};
}
