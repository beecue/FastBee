package com.fastbee.ai.controller;

import com.fastbee.ai.domain.dto.AiProviderRequest;
import com.fastbee.ai.service.IAiProviderService;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.fastbee.ai.domain.vo.AiResponses;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

/** 厂商管理入口，写入时从登录上下文获取操作人。 */
@Tag(name = "厂商管理")
@ApiResponse(responseCode = "403", description = "首次登录须修改密码，needChangePwd 为 true",
    content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
@RestController
@RequestMapping("/ai/provider")
public class AiProviderController {
    private final IAiProviderService service;

    public AiProviderController(IAiProviderService service) {
        this.service = service;
    }

    /** 查询厂商列表。 */
    @GetMapping("/list")
    @SaCheckPermission("ai:provider:list")
    @Operation(summary = "查询厂商列表", description = "需要 ai:provider:list 权限。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.Providers.class)))
    public AjaxResult list() {
        return AjaxResult.success(service.list());
    }

    /** 按主键查询厂商。不存在时返回 MISSING。 */
    @GetMapping("/{id}")
    @SaCheckPermission("ai:provider:query")
    @Operation(summary = "按主键查询厂商", description = "需要 ai:provider:query 权限。不存在时返回 MISSING。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.Provider.class)))
    public AjaxResult detail(@Parameter(description = "厂商主键，十进制长整数") @PathVariable long id) {
        return AjaxResult.success(service.get(id));
    }

    /** 新增厂商。需写入密钥。 */
    @PostMapping
    @SaCheckPermission("ai:provider:add")
    @Operation(summary = "新增厂商", description = "需要 ai:provider:add 权限。需写入密钥。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
    public AjaxResult create(
        @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = "application/json",
                schema = @Schema(allOf = AiProviderRequest.class, requiredProperties = "apiKey"),
                schemaProperties = @SchemaProperty(name = "apiKey", schema = @Schema(type = "string",
                    description = "新增必须提供密钥，仅写入", accessMode = Schema.AccessMode.WRITE_ONLY,
                    minLength = 1, maxLength = 1024, pattern = "^[!-~]+$"))))
        @RequestBody AiProviderRequest input) {
        service.save(null, input, SecurityUtils.getUserId());
        return AjaxResult.success();
    }

    /** 编辑厂商。适配类型、地址不变且已配置时可留空保留原密钥。 */
    @PutMapping("/{id}")
    @SaCheckPermission("ai:provider:edit")
    @Operation(summary = "编辑厂商", description = "需要 ai:provider:edit 权限。适配类型、地址不变且已配置时可留空保留原密钥。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
    public AjaxResult update(@Parameter(description = "厂商主键，十进制长整数") @PathVariable long id,
                             @RequestBody AiProviderRequest input) {
        service.save(id, input, SecurityUtils.getUserId());
        return AjaxResult.success();
    }

    /** 删除厂商。仍关联模型时返回 REFERENCED。 */
    @DeleteMapping("/{id}")
    @SaCheckPermission("ai:provider:remove")
    @Operation(summary = "删除厂商", description = "需要 ai:provider:remove 权限。仍关联模型时返回 REFERENCED。",
               security = @SecurityRequirement(name = "Authorization"))
    @ApiResponse(responseCode = "200", description = "业务码 200 成功，401 未登录，403 无权限，业务错误见 errorCode",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = AiResponses.class)))
    public AjaxResult delete(@Parameter(description = "厂商主键，十进制长整数") @PathVariable long id) {
        service.delete(id);
        return AjaxResult.success();
    }
}
