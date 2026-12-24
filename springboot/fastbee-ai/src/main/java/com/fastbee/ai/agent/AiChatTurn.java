package com.fastbee.ai.agent;

/** 同一会话中已成功的完整一问一答。正文只供上下文构造，不输出到日志。 */
public record AiChatTurn(String question, String answer) {
    @Override public String toString() { return "AiChatTurn"; }
}
