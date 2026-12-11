import type {HttpClient} from '../../utils/request';import type {AdminReply} from '../../types/admin';
/** 设备列表原删除链直接依赖；本批不迁移SIP页面或协议。 */
export function createSipdeviceApi(http:HttpClient){return {delSipDeviceBySipId:(sipId:string)=>http.request<AdminReply>({url:'/sip/device/sipid/'+sipId,method:'delete'})};}
