package com.fastbee.ai.domain;

import java.time.LocalDateTime;

/** 本人会话的列表投影。标题取自首问，仅在有权的页面显示。turnNo 为已分配的最后轮次。 */
public record AiChatSession(String sessionId, String title, String status, int turnNo, LocalDateTime lastMessageAt) {
    @Override public String toString() { return "AiChatSession#" + sessionId; }
}
