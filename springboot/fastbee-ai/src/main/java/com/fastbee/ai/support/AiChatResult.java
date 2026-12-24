package com.fastbee.ai.support;

/**
 * 单轮终态，仅供事务写入。非成功时保留已生成片段及固定错误码，不传递原始异常。
 * @param elapsedMs 耗时，单位为毫秒
 * @param input 厂商输入 Token 数，未知时为空
 * @param output 厂商输出 Token 数，未知时为空
 */
public record AiChatResult(String status, String answer, String error, long elapsedMs, Integer input, Integer output) {
    @Override public String toString() { return "AiChatResult " + status; }
}
