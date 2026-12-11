import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createCenterApi(http:HttpClient){

// 查询设备的历史数据
function getDataCenterDeviceHistory(data: Entity) {
    return http.request<AdminReply>({
        url: '/data/center/deviceHistory',
        method: 'post',
        data: data,
    });
}

// 统计设备物模型指令下发数量
function getDataCenterCountThingsModelInvoke(query: Entity) {
    return http.request<AdminReply>({
        url: '/data/center/countThingsModelInvoke',
        method: 'get',
        params: query,
    });
}
return {getDataCenterDeviceHistory,getDataCenterCountThingsModelInvoke};
}
