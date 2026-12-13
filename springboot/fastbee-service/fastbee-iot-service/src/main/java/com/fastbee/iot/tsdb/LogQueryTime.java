package com.fastbee.iot.tsdb;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** 日志查询接受毫秒时间戳或本地日期时间，解析失败时不能悄悄扩大范围。 */
public final class LogQueryTime {
    private LogQueryTime() {
    }

    public static long epochMillis(String value) {
        if (value.matches("-?[0-9]+")) {
            return Long.parseLong(value);
        }
        LocalDateTime local = value.length() == 10 ? LocalDate.parse(value).atStartOfDay()
                : LocalDateTime.parse(value.replace(' ', 'T'));
        return local.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
