package com.fastbee.ai.domain;

import java.time.LocalDateTime;

/**
 * 运行记录中的单条消息，保留当时的厂商与模型编码。
 * @param content 问答正文，禁止写入日志
 * @param elapsedMs 回答耗时（毫秒），问题或未结束时可空
 * @param inputTokens 厂商未报告时为空
 * @param outputTokens 厂商未报告时为空
 */
public record AiChatMessage(long messageId, int turnNo, String role, String content, String providerCode,
                            String modelCode, String status, String errorCode, Long elapsedMs,
                            Integer inputTokens, Integer outputTokens, LocalDateTime createdAt) {
    @Override public String toString() { return "AiChatMessage#" + messageId; }
}
