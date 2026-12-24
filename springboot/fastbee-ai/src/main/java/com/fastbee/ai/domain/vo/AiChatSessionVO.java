package com.fastbee.ai.domain.vo;

import com.fastbee.ai.domain.AiChatSession;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/** 本人会话摘要。 */
@Schema(description = "本人会话摘要")
public record AiChatSessionVO(
    @Schema(description = "会话 UUID") String sessionId,
    @Schema(description = "会话标题") String title,
    @Schema(description = "最近一轮状态") String status,
    @Schema(description = "最后轮次") int turnNo,
    @Schema(description = "最后消息时间") LocalDateTime lastMessageAt) {
    /** 显式投影对外字段，避免内部数据随实体扩展意外暴露。 */
    public static AiChatSessionVO of(AiChatSession row) {
        return new AiChatSessionVO(row.sessionId(), row.title(), row.status(), row.turnNo(), row.lastMessageAt());
    }

    @Override public String toString() { return "AiChatSessionVO#" + sessionId; }
}
