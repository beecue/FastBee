package com.fastbee.ai.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import java.util.UUID;
import com.fastbee.ai.support.AiProblem;

/** 唯一发送请求。先检查原始 JSON 节点类型，不允许框架自动忽略未知字段或强转数字。 */
@Schema(description = "只接收本轮文字、唯一请求标识和可选的本人会话标识",
        additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record AiChatSendRequest(
    @Schema(description = "每次发送生成新的小写 UUID", format = "uuid", requiredMode = Schema.RequiredMode.REQUIRED) String requestId,
    @Schema(description = "首问可省略或为 null，续聊原样使用 threadId", format = "uuid", types = {"string", "null"},
            pattern = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$") String sessionId,
    @Schema(description = "非空白问题正文", minLength = 1, maxLength = 16000, requiredMode = Schema.RequiredMode.REQUIRED) String message) {
    @Override public String toString() { return "AiChatSendRequest#" + requestId; }

    /** 将原始请求解析为白名单字段。非法类型、额外字段或空问题抛出 INVALID。 */
    public static AiChatSendRequest parse(JsonNode body) {
        if (!body.isObject()) throw AiProblem.INVALID;
        body.fieldNames().forEachRemaining(k -> {
            if (!Set.of("sessionId", "requestId", "message").contains(k)) throw AiProblem.INVALID;
        });
        String message = body.path("message").textValue();
        if (message == null || message.isBlank() || message.length() > 16000 || message.indexOf(0) >= 0)
            throw AiProblem.INVALID;
        return new AiChatSendRequest(id(body.path("requestId").textValue()),
            body.hasNonNull("sessionId") ? id(body.get("sessionId").textValue()) : null, message);
    }

    /** 验证会话或请求的标准 UUID 字符串，不回显非法输入。 */
    public static String id(String s) {
        try {
            if (s != null && s.length() == 36 && UUID.fromString(s).toString().equals(s)) return s;
        } catch (IllegalArgumentException ignored) {
            // 统一拒绝，避免回显输入。
        }
        throw AiProblem.INVALID;
    }
}
