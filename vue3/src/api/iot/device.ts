import type { HttpClient } from '../../utils/request';
import type { Id } from '../../types';
import type { AdminReply, Entity } from '../../types/admin';
/** 保持原开源HTTP方法、路径和载荷；由当前会话请求工厂执行。 */
export function createDeviceApi(http:HttpClient){

// 查询设备列表
function listDevice(query: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/list',
        method: 'get',
        params: query,
    });
}

// 查询未授权设备列表
function listUnAuthDevice(query: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/unAuthlist',
        method: 'get',
        params: query,
    });
}

// 查询分组可添加设备分页列表
function listDeviceByGroup(query: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/listByGroup',
        method: 'get',
        params: query,
    });
}

// 查询设备简短列表
function listDeviceShort(query: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/shortList',
        method: 'get',
        params: query,
    });
}

// 查询设备变量概况
function listThingsModel(query: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/listThingsModel',
        method: 'get',
        params: query,
    });
}

// 查询所有设备简短列表
function listAllDeviceShort() {
    return http.request<AdminReply>({
        url: '/iot/device/all',
        method: 'get',
    });
}

// 查询设备详细
function getDevice(deviceId: Id) {
    return http.request<AdminReply>({
        url: '/iot/device/' + deviceId,
        method: 'get',
    });
}

// 设备数据同步
function deviceSynchronization(serialNumber: Id) {
    return http.request<AdminReply>({
        url: '/iot/device/synchronization/' + serialNumber,
        method: 'get',
    });
}

// 根据设备编号查询设备详细
function getDeviceBySerialNumber(serialNumber: Id) {
    return http.request<AdminReply>({
        url: '/iot/device/getDeviceBySerialNumber/' + serialNumber,
        method: 'get',
    });
}

// 查询设备统计信息
function getDeviceStatistic() {
    return http.request<AdminReply>({
        url: '/iot/device/statistic',
        method: 'get',
    });
}

// 查询设备运行状态详细
function getDeviceRunningStatus(params: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/runningStatus',
        method: 'get',
        params: params,
    });
}

// 查询设备物模型的值
function getDeviceThingsModelValue(deviceId: Id) {
    return http.request<AdminReply>({
        url: '/iot/device/thingsModelValue/' + deviceId,
        method: 'get',
    });
}

// 新增设备
function addDevice(data: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device',
        method: 'post',
        data: data,
    });
}

// 修改设备
function updateDevice(data: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device',
        method: 'put',
        data: data,
    });
}

// 删除设备
function delDevice(deviceId: Id) {
    return http.request<AdminReply>({
        url: '/iot/device/' + deviceId,
        method: 'delete',
    });
}

// 生成设备编号
function generatorDeviceNum(params: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/generator',
        method: 'get',
        params: params,
    });
}

function getGwDevCode(params: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/gwDevCount',
        method: 'get',
        params: params,
    });
}

//mqtt连接参数查看
function getMqttConnect(params: Entity) {
    return http.request<AdminReply>({
        url: '/iot/device/getMqttConnectData',
        method: 'get',
        params: params,
    });
}

return {listDevice,listUnAuthDevice,listDeviceByGroup,listDeviceShort,listThingsModel,listAllDeviceShort,getDevice,deviceSynchronization,getDeviceBySerialNumber,getDeviceStatistic,getDeviceRunningStatus,getDeviceThingsModelValue,addDevice,updateDevice,delDevice,generatorDeviceNum,getGwDevCode,getMqttConnect};
}
