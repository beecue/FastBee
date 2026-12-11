import type {HttpClient} from '../../utils/request';
import type {AdminReply,Entity} from '../../types/admin';
import type {Id} from '../../types';
/** 保留旧开源方法、路径及载荷；播放和校验的GET仍有业务副作用。 */
export function createSipConfigApi(http:HttpClient){
function getSipconfig(productId:Id,isDefault:boolean) {
  return http.request<AdminReply>({
    url: '/sip/sipconfig/' + productId+'/'+isDefault,
    method: 'get'
  })
}
function addSipconfig(data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/sipconfig',
    method: 'post',
    data: data
  })
}
function updateSipconfig(data:Entity) {
  return http.request<AdminReply>({
    url: '/sip/sipconfig',
    method: 'put',
    data: data
  })
}
function delSipconfigByProductId(productId:Id) {
  return http.request<AdminReply>({
    url: '/sip/sipconfig/product/' + productId,
    method: 'delete'
  })
}
return {getSipconfig,addSipconfig,updateSipconfig,delSipconfigByProductId};
}
