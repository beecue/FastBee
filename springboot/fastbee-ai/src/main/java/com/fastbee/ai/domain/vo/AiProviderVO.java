package com.fastbee.ai.domain.vo;

import com.fastbee.ai.domain.AiProvider;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fastbee.ai.support.AiProblem;

/** 厂商公开信息。 */
@Schema(description = "厂商公开信息")
public record AiProviderVO(
    @Schema(description = "厂商 ID，十进制字符串") String providerId,
    @Schema(description = "厂商编码") String code,
    @Schema(description = "名称") String name,
    @Schema(description = "文本适配类型") String adapter,
    @Schema(description = "服务地址") String endpoint,
    @Schema(description = "是否启用") boolean enabled,
    @Schema(description = "是否已设置密钥") boolean configured) {
    /** 显式投影对外字段，避免内部数据随实体扩展意外暴露。 */
    public static AiProviderVO of(AiProvider row) {
        if (row == null) throw AiProblem.MISSING;
        return new AiProviderVO(Long.toString(row.providerId()), row.code(), row.name(), row.adapter(),
            row.endpoint(), row.enabled(), row.configured());
    }
}
