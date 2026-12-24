package com.fastbee.ai.domain.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/** 新增及编辑厂商共用的输入，禁止记录原始请求。 */
@Schema(description = "厂商配置，新增或变更适配类型、地址时需提供密钥")
public record AiProviderRequest(
    @Schema(description = "唯一厂商编码", maxLength = 64, requiredMode = Schema.RequiredMode.REQUIRED) String code,
    @Schema(description = "厂商名称", maxLength = 100, requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(description = "文本适配类型", allowableValues = {"OPENAI", "DASHSCOPE"}, requiredMode = Schema.RequiredMode.REQUIRED) String adapter,
    @Schema(description = "HTTPS 服务地址，不带尾斜线", maxLength = 512, requiredMode = Schema.RequiredMode.REQUIRED) String endpoint,
    @Schema(description = "是否启用", requiredMode = Schema.RequiredMode.REQUIRED) Boolean enabled,
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(description = "仅写入。编辑时仅原适配类型及地址不变且已配置才可留空保留原密钥",
            types = {"string", "null"}, accessMode = Schema.AccessMode.WRITE_ONLY, maxLength = 1024) String apiKey) {
    @Override public String toString() { return "AiProviderRequest"; }
}
