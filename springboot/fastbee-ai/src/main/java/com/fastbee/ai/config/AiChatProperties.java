package com.fastbee.ai.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 限制单实例生成资源，沿用原配置键和安全上下限。
 * @param concurrent 并发生成数
 * @param perMinute 每个登录用户每分钟允许的请求数
 * @param timeoutSeconds 服务端单轮时限（秒）
 */
@Component
public record AiChatProperties(
    @Value("${fastbee.ai.concurrent:24}") int concurrent,
    @Value("${fastbee.ai.per-minute:12}") int perMinute,
    @Value("${fastbee.ai.timeout-seconds:120}") int timeoutSeconds) {
    public AiChatProperties {
        concurrent = Math.clamp(concurrent, 1, 128);
        perMinute = Math.clamp(perMinute, 1, 120);
        timeoutSeconds = Math.clamp(timeoutSeconds, 1, 120);
    }
}
