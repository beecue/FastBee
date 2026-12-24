package com.fastbee.ai.domain.vo;

import com.fastbee.ai.domain.AiChatMessage;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

/** 本人会话消息。 */
@Schema(description = "本人会话消息")
public record AiChatMessageVO(
    @Schema(description = "消息 ID，十进制字符串") String messageId,
    @Schema(description = "轮次") int turnNo,
    @Schema(description = "角色 user 或 assistant") String role,
    @Schema(description = "消息正文") String content,
    @Schema(description = "调用时厂商编码") String providerCode,
    @Schema(description = "调用时模型编码") String modelCode,
    @Schema(description = "RUNNING、SUCCESS、FAILED、CANCELLED、TIMEOUT 或 UNKNOWN") String status,
    @Schema(description = "脱敏错误码，可空", types = {"string", "null"}) String errorCode,
    @Schema(description = "回答耗时（毫秒），可空", types = {"integer", "null"}) Long elapsedMs,
    @Schema(description = "输入 Token 数，未知可空", types = {"integer", "null"}) Integer inputTokens,
    @Schema(description = "输出 Token 数，未知可空", types = {"integer", "null"}) Integer outputTokens,
    @Schema(description = "创建时间") LocalDateTime createdAt) {
    /** 显式投影对外字段，避免内部数据随实体扩展意外暴露。 */
    public static AiChatMessageVO of(AiChatMessage row) {
        return new AiChatMessageVO(Long.toString(row.messageId()), row.turnNo(), row.role(), row.content(),
            row.providerCode(), row.modelCode(), row.status(), row.errorCode(), row.elapsedMs(),
            row.inputTokens(), row.outputTokens(), row.createdAt());
    }

    @Override public String toString() { return "AiChatMessageVO#" + messageId; }
}
