package com.fastbee.data.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.fastbee.common.annotation.Log;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.enums.BusinessType;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.iot.service.bundle.ProductBundle;
import com.fastbee.iot.service.bundle.ProductBundleImportService;
import com.fastbee.iot.service.bundle.ProductBundleImportService.FieldError;
import com.fastbee.iot.service.bundle.ProductBundleImportService.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Set;

@Tag(name = "产品 JSON 联合导入")
@RestController
@RequestMapping("/iot/product/importBundle")
public class ProductBundleImportController {
    private static final Set<String> TEMPLATES = Set.of("full", "product", "model", "device", "schema");
    private final ProductBundleImportService service;
    private final MessageSource messages;

    public ProductBundleImportController(ProductBundleImportService service, MessageSource messages) {
        this.service = service;
        this.messages = messages;
    }

    @Operation(summary = "下载产品联合导入模板")
    @SaCheckPermission(value = {"iot:product:add", "iot:device:add"}, mode = SaMode.OR)
    @GetMapping("/template")
    public ResponseEntity<byte[]> template(@RequestParam(value = "kind", defaultValue = "full") String kind)
            throws IOException {
        if (!TEMPLATES.contains(kind)) {
            return ResponseEntity.badRequest().build();
        }
        ClassPathResource resource = new ClassPathResource("imports/product-bundle/" + kind + ".json");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"product-bundle-" + kind + ".json\"")
                .body(resource.getContentAsByteArray());
    }

    @Operation(summary = "预检或导入产品、物模型和设备")
    @SaCheckPermission(value = {"iot:product:add", "iot:device:add"}, mode = SaMode.OR)
    @Log(title = "产品 JSON 联合导入", businessType = BusinessType.IMPORT,
            isSaveRequestData = false, isSaveResponseData = false)
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public AjaxResult importBundle(@RequestParam(value = "file", required = false) MultipartFile file,
                                   @RequestParam(value = "dryRun", defaultValue = "false") boolean dryRun,
                                   @RequestParam(value = "targetProductId", required = false) Long targetProductId) {
        try {
            return AjaxResult.success(service.importBundle(file, dryRun, targetProductId, SecurityUtils.getLoginUser()));
        } catch (ProductBundle.Invalid invalid) {
            return failure(dryRun, invalid.path, invalid.code);
        } catch (DataAccessException failure) {
            // 此处已退出事务。禁止把数据库语句、设备编号或凭据拼进响应。
            return failure(dryRun, "file", "write");
        }
    }

    private AjaxResult failure(boolean dryRun, String path, String code) {
        String message = messages.getMessage("bundle." + code, null, LocaleContextHolder.getLocale());
        if ("denied".equals(code) || "access".equals(code)) {
            return AjaxResult.error(403, message);
        }
        Result result = new Result(dryRun, false, null, 0, 0, 0, false, List.of(new FieldError(path, code, message)));
        return dryRun ? AjaxResult.success(result) : AjaxResult.error(path + " · " + message, result);
    }
}
