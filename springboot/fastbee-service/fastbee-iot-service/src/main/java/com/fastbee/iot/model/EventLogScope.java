package com.fastbee.iot.model;

import java.util.List;

/** 仅服务端构造。用户为空表示全局查看指定设备，范围仍须受设备 ID 约束。 */
public record EventLogScope(List<Long> deviceIds, Long viewerId) {
    public EventLogScope {
        deviceIds = List.copyOf(deviceIds);
    }

    public boolean isEmpty() {
        return deviceIds.isEmpty();
    }
}
