package com.fastbee.ai.controller;

import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.service.IAiChatMessageService;
import com.fastbee.ai.service.IAiChatSessionService;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.fastbee.ai.domain.vo.AiResponses;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** 当前用户的运行记录，不允许客户端指定用户。 */
@Tag(name = "运行记录")
@ApiResponse(responseCode = "403", description = "首次登录须修改密码，needChangePwd 为 true",
    content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
@RestController
@RequestMapping("/ai/chatRecord")
public class AiChatRecordController {
    private final IAiChatSessionService sessions;
    private final IAiChatMessageService messages;

    public AiChatRecordController(IAiChatSessionService sessions, IAiChatMessageService messages) {
        this.sessions = sessions;
        this.messages = messages;
    }

    /** 分页查询本人的会话。标题和状态默认空字符串，页码从 1 开始。 */
    @GetMapping("/list")
    @SaCheckPermission("ai:chatRecord:list")
    @Operation(summary = "分页查询本人的会话", description = "需要 ai:chatRecord:list 权限。标题和状态默认空字符串，页码从 1 开始。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.Sessions.class)))
    public AjaxResult list(
        @Parameter(description = "标题关键字，最多 100 字符") @RequestParam(defaultValue = "") String title,
        @Parameter(description = "状态，省略或传空字符串查全部", allowEmptyValue = true)
        @Schema(allowableValues = {"", "RUNNING", "SUCCESS", "FAILED", "CANCELLED", "TIMEOUT", "UNKNOWN"})
        @RequestParam(defaultValue = "") String status,
        @Parameter(description = "页码，1 至 1000000") @RequestParam(defaultValue = "1") int pageNum,
        @Parameter(description = "每页 1 至 100 条") @RequestParam(defaultValue = "15") int pageSize) {
        return AjaxResult.success(sessions.list(SecurityUtils.getUserId(), title, status, pageNum, pageSize));
    }

    /** 查询本人会话的消息。不可见时返回 MISSING。 */
    @GetMapping("/{sessionId}")
    @SaCheckPermission("ai:chatRecord:query")
    @Operation(summary = "查询本人会话的消息", description = "需要 ai:chatRecord:query 权限。不可见时返回 MISSING。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.Messages.class)))
    public AjaxResult detail(@Parameter(description = "本人会话的小写 UUID") @PathVariable String sessionId) {
        return AjaxResult.success(messages.detail(SecurityUtils.getUserId(), AiChatSendRequest.id(sessionId)));
    }

    /** 删除本人会话。仍在生成时返回 BUSY。 */
    @DeleteMapping("/{sessionId}")
    @SaCheckPermission("ai:chatRecord:remove")
    @Operation(summary = "删除本人会话", description = "需要 ai:chatRecord:remove 权限。仍在生成时返回 BUSY。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
    public AjaxResult remove(@Parameter(description = "本人会话的小写 UUID") @PathVariable String sessionId) {
        sessions.delete(SecurityUtils.getUserId(), AiChatSendRequest.id(sessionId));
        return AjaxResult.success();
    }
}
