import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createScriptApi(http:HttpClient){

// 查询规则引擎脚本列表
function listScript(query: Entity) {
    return http.request<AdminReply>({
        url: '/iot/script/list',
        method: 'get',
        params: query,
    });
}

// 查询规则引擎脚本详细
function getScript(scriptId: Id) {
    return http.request<AdminReply>({
        url: '/iot/script/' + scriptId,
        method: 'get',
    });
}

// 查询规则引擎脚本日志
function getScriptLog(scriptId: Id) {
    return http.request<AdminReply>({
        url: '/iot/script/log/' + scriptId,
        method: 'get',
    });
}


// 新增规则引擎脚本
function addScript(data: Entity) {
    return http.request<AdminReply>({
        url: '/iot/script',
        method: 'post',
        data: data,
    });
}

// 修改规则引擎脚本
function updateScript(data: Entity) {
    return http.request<AdminReply>({
        url: '/iot/script',
        method: 'put',
        data: data,
    });
}

// 删除规则引擎脚本
function delScript(scriptId: Id) {
    return http.request<AdminReply>({
        url: '/iot/script/' + scriptId,
        method: 'delete',
    });
}

// 验证规则脚本
function validateScript(scriptData: Entity) {
    return http.request<AdminReply>({
        url: '/iot/script/validate',
        method: 'post',
        data: scriptData,
    });
}

return {listScript,getScript,getScriptLog,addScript,updateScript,delScript,validateScript};
}
