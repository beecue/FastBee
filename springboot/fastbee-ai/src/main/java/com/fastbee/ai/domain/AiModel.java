package com.fastbee.ai.domain;

import java.math.BigDecimal;

/**
 * 文本模型配置，只读取 CHAT 类型。
 * @param contextLength 总上下文上限，单位为 Token
 * @param maxTokens 本轮预留输出 Token 数
 * @param defaultModel 是否占用全局唯一的默认槽位
 */
public record AiModel(long modelId, long providerId, String code, String name, int contextLength,
                      int maxTokens, BigDecimal temperature, BigDecimal topP, boolean enabled, boolean defaultModel) {}
