package com.fastbee.ai.controller;

import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.service.AiChatService;
import com.fastbee.ai.support.AiProblem;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.fastbee.ai.domain.vo.AiResponses;
import com.fastbee.common.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** 物联网助手的唯一发送入口，保留原始节点以执行严格的输入校验。 */
@Tag(name = "物联网助手")
@ApiResponse(responseCode = "403", description = "首次登录须修改密码，needChangePwd 为 true",
    content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
@RestController
@RequestMapping("/ai/chat")
public class AiChatController {
    private final AiChatService streams;

    public AiChatController(AiChatService streams) {
        this.streams = streams;
    }

    /**
     * 校验协议和请求后以当前用户发起一轮生成，关闭代理缓冲及缓存。
     * @param protocol 固定为 agui-v1
     * @param body 当前问题、请求标识、可选本人会话标识和可选本轮模型
     * @param response 写入流式响应头
     * @return 当前轮的单向事件流
     * @throws AiProblem 协议错误、会话不可用或资源不足时在建流前拒绝
     */
    @PostMapping(value = "/send/stream", consumes = MediaType.APPLICATION_JSON_VALUE,
                 produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @SaCheckPermission("ai:chat:add")
    @Operation(summary = "发送本轮问题并接收文本增量",
        description = "需要 ai:chat:add 权限。首问省略 sessionId，续聊使用原 threadId。"
            + "指定 modelId 时另需 ai:model:list 权限，仅影响本轮，不修改默认配置。每轮使用新的 requestId，禁止自动重发。",
        security = @SecurityRequirement(name = "Authorization"),
        parameters = @Parameter(name = "language", in = ParameterIn.HEADER, description = "提示语言，如 zh-CN 或 en-US",
            schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "200", description = "建流前拒绝返回 JSON，建流后只通过事件报告终态",
        content = {
            @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class,
                description = "401 未登录，403 无权限，参数错误、重复请求或限流等见 errorCode")),
            @Content(mediaType = "text/event-stream", schema = @Schema(type = "string",
                description = "每帧 data 为 JSON，含 type、threadId、runId 和字符串 messageId。"
                    + "RUN_STARTED 后依次为 TEXT_MESSAGE_START、TEXT_MESSAGE_CONTENT（delta 增量）、"
                    + "TEXT_MESSAGE_END、RUN_FINISHED。异常以 RUN_ERROR（固定 code 和本地化 message）结束。"))
        })
    public SseEmitter send(
        @Parameter(description = "流协议版本", schema = @Schema(allowableValues = "agui-v1"))
        @RequestHeader("X-Fastbee-AI-Protocol") String protocol,
        @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiChatSendRequest.class)))
        @RequestBody JsonNode body, HttpServletResponse response) {
        if (!"agui-v1".equals(protocol)) throw AiProblem.INVALID;
        AiChatSendRequest ask = AiChatSendRequest.parse(body);
        // 在限流、查询和建流前校验显式选模权限，未指定时仍只需对话权限。
        if (ask.modelId() != null) StpUtil.checkPermission("ai:model:list");
        response.setHeader("Cache-Control", "no-store, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return streams.open(SecurityUtils.getUserId(), LocaleContextHolder.getLocale(), ask);
    }
}
