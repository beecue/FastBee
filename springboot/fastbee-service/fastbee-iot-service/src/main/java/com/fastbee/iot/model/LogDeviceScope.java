package com.fastbee.iot.model;

import java.util.List;

/** 日志归属只取稳定设备 ID。空集合表示无可见设备，不能放宽到按当前编号匹配。 */
public record LogDeviceScope(List<Long> deviceIds) {
    public LogDeviceScope {
        deviceIds = List.copyOf(deviceIds);
    }

    public boolean isEmpty() {
        return deviceIds.isEmpty();
    }
}
