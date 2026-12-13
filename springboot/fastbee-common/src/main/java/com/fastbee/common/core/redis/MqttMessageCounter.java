package com.fastbee.common.core.redis;

import com.fastbee.common.constant.FastBeeConstant;
import com.fastbee.common.utils.date.DateUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/** MQTT 消息按项目时区的自然日统计，累计键及其计数口径保持不变。 */
@Component
public class MqttMessageCounter {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of(DateUtils.TIME_ZONE_DEFAULT);
    // RedisCache.incr2 的过期单位是小时。过期只负责清理，换日由键上的日期决定。
    private static final long RETENTION_HOURS = 48L;

    private final RedisCache redisCache;
    private final Clock clock;

    @Autowired
    public MqttMessageCounter(RedisCache redisCache) {
        this(redisCache, Clock.systemUTC());
    }

    public MqttMessageCounter(RedisCache redisCache, Clock clock) {
        this.redisCache = redisCache;
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), BUSINESS_ZONE);
    }

    public static String dailyKey(String prefix, LocalDate day) {
        return prefix + ":" + day;
    }

    public void sent() {
        increment(FastBeeConstant.REDIS.MESSAGE_SEND_TOTAL, FastBeeConstant.REDIS.MESSAGE_SEND_TODAY);
    }

    public void received() {
        increment(FastBeeConstant.REDIS.MESSAGE_RECEIVE_TOTAL, FastBeeConstant.REDIS.MESSAGE_RECEIVE_TODAY);
    }

    private void increment(String cumulativeKey, String dailyPrefix) {
        String key = dailyKey(dailyPrefix, today());
        redisCache.incr2(cumulativeKey, -1L);
        redisCache.incr2(key, RETENTION_HOURS);
    }
}
