package com.fastbee.ai.model;

import com.fastbee.ai.agent.AiChatRun;
import com.fastbee.ai.domain.AiModel;
import com.fastbee.ai.support.AiProblem;
import io.agentscope.core.model.ExecutionConfig;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.transport.HttpTransport;
import io.agentscope.extensions.model.dashscope.DashScopeChatModel;
import io.agentscope.extensions.model.dashscope.EndpointType;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import java.time.Duration;

/** 只装配 OpenAI 兼容和 DashScope 原生文本模型，禁用自动重试及搜索。 */
public final class AiTextModels {
    private AiTextModels() {}

    /** 同一请求最多发起一次，调用时限为 110 秒。 */
    public static final ExecutionConfig ONCE = ExecutionConfig.builder().timeout(Duration.ofSeconds(110))
        .maxAttempts(1).retryOn(error -> false).build();

    /** 只生成文本，传递已校验的采样参数和单次调用预算。 */
    public static GenerateOptions options(AiModel m) {
        return GenerateOptions.builder().temperature(m.temperature().doubleValue()).topP(m.topP().doubleValue())
            .stream(true).maxTokens(m.maxTokens()).executionConfig(ONCE).build();
    }

    /** 依据已启用的厂商类型创建模型，不支持的类型直接拒绝，不回退。 */
    public static Model adapter(AiChatRun run, String secret, HttpTransport http) {
        var p = run.provider();
        var m = run.model();
        return switch (p.adapter()) {
            case "OPENAI" -> OpenAIChatModel.builder().modelName(m.code()).baseUrl(p.endpoint()).apiKey(secret)
                .stream(true).httpTransport(http).contextWindowSize(m.contextLength()).generateOptions(options(m)).build();
            case "DASHSCOPE" -> DashScopeChatModel.builder().modelName(m.code()).baseUrl(p.endpoint()).apiKey(secret)
                .endpointType(EndpointType.TEXT).enableSearch(false).enableThinking(false).stream(true)
                .httpTransport(http).contextWindowSize(m.contextLength()).defaultOptions(options(m)).build();
            default -> throw AiProblem.INVALID;
        };
    }
}
