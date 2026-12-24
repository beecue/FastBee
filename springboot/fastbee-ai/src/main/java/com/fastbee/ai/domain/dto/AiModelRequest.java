package com.fastbee.ai.domain.dto;

import java.math.BigDecimal;
import io.swagger.v3.oas.annotations.media.Schema;

/** 文本模型的写入参数。输出预算需至少额外留出 513 个 Token。 */
@Schema(description = "聊天模型配置，仅支持文本")
public record AiModelRequest(
    // minimum、maximum 只约束整数。字符串保留前导零，19 位有效数字按首次低于 Long.MAX_VALUE 的位置分段。
    @Schema(description = "关联厂商 ID，范围 1 到 9223372036854775807。前端应传十进制字符串以保留精度，也接受整数",
            types = {"string", "integer"}, minimum = "1", maximum = "9223372036854775807",
            pattern = "^0*" + AiModelRequest.POSITIVE_LONG + "$",
            requiredMode = Schema.RequiredMode.REQUIRED) long providerId,
    @Schema(description = "厂商内唯一模型编码", maxLength = 128, requiredMode = Schema.RequiredMode.REQUIRED) String code,
    @Schema(description = "模型名称", maxLength = 100, requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(description = "上下文 Token 上限", minimum = "1024", maximum = "1048576", requiredMode = Schema.RequiredMode.REQUIRED) int contextLength,
    @Schema(description = "最大输出 Token 数", minimum = "1", maximum = "32768", requiredMode = Schema.RequiredMode.REQUIRED) int maxTokens,
    @Schema(description = "温度，至多三位小数", minimum = "0", maximum = "2", requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal temperature,
    @Schema(description = "核采样概率，至多三位小数", minimum = "0.001", maximum = "1", requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal topP,
    @Schema(description = "是否启用", requiredMode = Schema.RequiredMode.REQUIRED) Boolean enabled,
    @Schema(description = "是否设为唯一默认模型，须启用模型及厂商", requiredMode = Schema.RequiredMode.REQUIRED) Boolean defaultModel) {
    // 模型和厂商共用 1 到 Long.MAX_VALUE 的有效十进制部分。是否接受前导零由各请求单独约定。
    static final String POSITIVE_LONG = "(?:[1-9][0-9]{0,17}|[1-8][0-9]{18}|9[0-1][0-9]{17}|92[0-1][0-9]{16}"
        + "|922[0-2][0-9]{15}|9223[0-2][0-9]{14}|92233[0-6][0-9]{13}|922337[0-1][0-9]{12}"
        + "|92233720[0-2][0-9]{10}|922337203[0-5][0-9]{9}|9223372036[0-7][0-9]{8}"
        + "|92233720368[0-4][0-9]{7}|922337203685[0-3][0-9]{6}|9223372036854[0-6][0-9]{5}"
        + "|92233720368547[0-6][0-9]{4}|922337203685477[0-4][0-9]{3}"
        + "|9223372036854775[0-7][0-9]{2}|922337203685477580[0-7])";
}
