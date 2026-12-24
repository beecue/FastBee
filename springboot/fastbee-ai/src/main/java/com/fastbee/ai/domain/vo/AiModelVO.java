package com.fastbee.ai.domain.vo;

import com.fastbee.ai.domain.AiModel;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fastbee.ai.support.AiProblem;
import java.math.BigDecimal;

/** 文本模型配置。 */
@Schema(description = "文本模型配置")
public record AiModelVO(
    @Schema(description = "模型 ID，十进制字符串") String modelId,
    @Schema(description = "厂商 ID，十进制字符串") String providerId,
    @Schema(description = "模型编码") String code,
    @Schema(description = "名称") String name,
    @Schema(description = "上下文 Token 上限") int contextLength,
    @Schema(description = "输出 Token 上限") int maxTokens,
    @Schema(description = "温度") BigDecimal temperature,
    @Schema(description = "核采样概率") BigDecimal topP,
    @Schema(description = "是否启用") boolean enabled,
    @Schema(description = "是否为默认模型") boolean defaultModel) {
    /** 显式投影对外字段，避免内部数据随实体扩展意外暴露。 */
    public static AiModelVO of(AiModel row) {
        if (row == null) throw AiProblem.MISSING;
        return new AiModelVO(Long.toString(row.modelId()), Long.toString(row.providerId()), row.code(), row.name(),
            row.contextLength(), row.maxTokens(), row.temperature(), row.topP(), row.enabled(), row.defaultModel());
    }
}
