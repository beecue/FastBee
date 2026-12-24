package com.fastbee.ai.controller;

import com.fastbee.ai.domain.dto.AiModelRequest;
import com.fastbee.ai.service.IAiModelService;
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

/** 模型管理入口，写入时从登录上下文获取操作人。 */
@Tag(name = "模型管理")
@ApiResponse(responseCode = "403", description = "首次登录须修改密码，needChangePwd 为 true",
    content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
@RestController
@RequestMapping("/ai/model")
public class AiModelController {
    private final IAiModelService service;

    public AiModelController(IAiModelService service) {
        this.service = service;
    }

    /** 查询模型列表。 */
    @GetMapping("/list")
    @SaCheckPermission("ai:model:list")
    @Operation(summary = "查询模型列表", description = "需要 ai:model:list 权限。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.Models.class)))
    public AjaxResult list() {
        return AjaxResult.success(service.list());
    }

    /** 按主键查询模型。不存在时返回 MISSING。 */
    @GetMapping("/{id}")
    @SaCheckPermission("ai:model:query")
    @Operation(summary = "按主键查询模型", description = "需要 ai:model:query 权限。不存在时返回 MISSING。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.Model.class)))
    public AjaxResult detail(@Parameter(description = "模型主键，十进制长整数") @PathVariable long id) {
        return AjaxResult.success(service.get(id));
    }

    /** 新增模型。设置默认模型时旧默认值自动取消。 */
    @PostMapping
    @SaCheckPermission("ai:model:add")
    @Operation(summary = "新增模型", description = "需要 ai:model:add 权限。设置默认模型时旧默认值自动取消。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
    public AjaxResult create(@RequestBody AiModelRequest input) {
        service.save(null, input, SecurityUtils.getUserId());
        return AjaxResult.success();
    }

    /** 编辑模型。设置默认模型时旧默认值自动取消。 */
    @PutMapping("/{id}")
    @SaCheckPermission("ai:model:edit")
    @Operation(summary = "编辑模型", description = "需要 ai:model:edit 权限。设置默认模型时旧默认值自动取消。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
    public AjaxResult update(@Parameter(description = "模型主键，十进制长整数") @PathVariable long id,
                             @RequestBody AiModelRequest input) {
        service.save(id, input, SecurityUtils.getUserId());
        return AjaxResult.success();
    }

    /** 删除模型。保留历史问答快照。 */
    @DeleteMapping("/{id}")
    @SaCheckPermission("ai:model:remove")
    @Operation(summary = "删除模型", description = "需要 ai:model:remove 权限。保留历史问答快照。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
    public AjaxResult delete(@Parameter(description = "模型主键，十进制长整数") @PathVariable long id) {
        service.delete(id);
        return AjaxResult.success();
    }
}
