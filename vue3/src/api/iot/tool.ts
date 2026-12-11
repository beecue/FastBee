import type { HttpClient } from '../../utils/request';
import type { Entity, AdminReply } from '../../types/admin';
export function createToolApi(http:HttpClient){
return {listUser:(query:Entity)=>http.request<AdminReply>({url:'/iot/tool/userList',method:'get',params:query})};
}
