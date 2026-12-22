package com.fastbee.data.controller;

import java.beans.PropertyEditorSupport;
import java.text.ParseException;
import java.util.Date;
import java.util.List;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.PropertyAccessException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.BindingResult;
import org.springframework.validation.DefaultBindingErrorProcessor;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.fastbee.common.annotation.Log;
import com.fastbee.common.core.controller.BaseController;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.enums.BusinessType;
import com.fastbee.iot.domain.FunctionLog;
import com.fastbee.iot.service.IFunctionLogService;
import com.fastbee.common.utils.DateUtils;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.common.core.page.TableDataInfo;
import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 设备服务下发日志Controller
 * 
 * @author kerwincui
 * @date 2022-10-22
 */
@Tag(name = "设备服务下发日志")
@RestController
@RequestMapping("/iot/log")
public class FunctionLogController extends BaseController
{
    @Autowired
    private IFunctionLogService functionLogService;
    @Autowired
    private IotDataAccessGuard dataAccessGuard;

    /** 只处理服务日志表单。日期绑定为 Date 后，纯日期与显式零点已无法区分。 */
    @InitBinder("functionLog")
    public void bindLogRange(WebDataBinder binder) {
        List<String> dateFields = List.of("beginTime", "endTime");
        // 全局处理器展示首个字段错误。仅替换本表单的类型转换提示，保留绑定失败和字段顺序。
        binder.setBindingErrorProcessor(new DefaultBindingErrorProcessor() {
            @Override
            public void processPropertyAccessException(PropertyAccessException ex, BindingResult result) {
                String field = ex.getPropertyName();
                String key = null;
                if (ex instanceof TypeMismatchException && field != null) {
                    key = switch (field) {
                        case "id" -> "iot.functionLog.id.invalid";
                        case "deviceId" -> "iot.functionLog.deviceId.invalid";
                        case "funType" -> "iot.functionLog.funType.invalid";
                        case "mode" -> "iot.functionLog.mode.invalid";
                        case "userId" -> "iot.functionLog.userId.invalid";
                        case "resultCode" -> "iot.functionLog.resultCode.invalid";
                        case "beginTime", "endTime" -> "iot.functionLog.date.invalid";
                        // 集合整体和下标绑定可能分别失败，不改变属性名或首错顺序。
                        default -> field.equals("list") || field.startsWith("list[")
                                ? "iot.functionLog.list.invalid" : null;
                    };
                }
                if (key != null) {
                    result.addError(new FieldError(result.getObjectName(), field, null, true,
                            result.resolveMessageCodes(ex.getErrorCode(), field), null,
                            MessageUtils.message(key)));
                    return;
                }
                super.processPropertyAccessException(ex, result);
            }
        });
        for (String field : dateFields) {
            binder.registerCustomEditor(Date.class, field, new PropertyEditorSupport() {
                @Override
                public void setAsText(String text) {
                    if (text == null || text.isBlank()) {
                        setValue(null);
                        return;
                    }
                    String value = text.trim().replace('/', '-').replace('.', '-');
                    try {
                        Date time = DateUtils.parseDateStrictly(value, "yyyy-MM-dd", "yyyy-MM-dd HH:mm:ss",
                                "yyyy-MM-dd HH:mm", "yyyy-MM");
                        if ("endTime".equals(field) && value.matches("[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}")) {
                            ((FunctionLog) binder.getTarget()).includeEndDay(time);
                        }
                        setValue(time);
                    } catch (ParseException ex) {
                        throw new IllegalArgumentException(ex);
                    }
                }
            });
        }
    }

    /**
     * 查询设备服务下发日志列表
     */
    @Operation(summary = "查询设备服务下发日志列表")
    @SaCheckPermission("iot:log:list")
    @GetMapping("/list")
    public TableDataInfo list(FunctionLog functionLog)
    {
        return getDataTable(selectVisibleLogs(functionLog, true));
    }

    private List<FunctionLog> selectVisibleLogs(FunctionLog functionLog, boolean paged) {
        try {
            if (!dataAccessGuard.canReadUnassignedLogs(functionLog.getDeviceId())) {
                return List.of();
            }
            if (paged) {
                startPage();
            }
            return functionLogService.selectFunctionLogList(functionLog);
        } finally {
            clearPage();
        }
    }

    /**
     * 导出设备服务下发日志列表
     */
    @Operation(summary = "导出设备服务下发日志列表")
    @SaCheckPermission("iot:log:export")
    @Log(title = "设备服务下发日志", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public void export(HttpServletResponse response, FunctionLog functionLog)
    {
        List<FunctionLog> list = selectVisibleLogs(functionLog, false);
        ExcelUtil<FunctionLog> util = new ExcelUtil<FunctionLog>(FunctionLog.class);
        util.exportExcel(response, list, "设备服务下发日志数据");
    }

    /**
     * 获取设备服务下发日志详细信息
     */
    @Operation(summary = "获取设备服务下发日志详细信息")
    @SaCheckPermission("iot:log:query")
    @GetMapping(value = "/{id}")
    public AjaxResult getInfo(@PathVariable("id") Long id,
                              @RequestParam(value = "deviceId", required = false) Long deviceId)
    {
        FunctionLog log = dataAccessGuard.canReadUnassignedLogs(deviceId)
                ? functionLogService.selectFunctionLogById(id) : null;
        return AjaxResult.success(log);
    }

    /**
     * 新增设备服务下发日志
     */
    @Operation(summary = "新增设备服务下发日志")
    @SaCheckPermission("iot:log:add")
    @Log(title = "设备服务下发日志", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody FunctionLog functionLog)
    {
        return toAjax(functionLogService.insertFunctionLog(functionLog));
    }

    /**
     * 修改设备服务下发日志
     */
    @Operation(summary = "修改设备服务下发日志")
    @SaCheckPermission("iot:log:edit")
    @Log(title = "设备服务下发日志", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody FunctionLog functionLog)
    {
        return toAjax(functionLogService.updateFunctionLog(functionLog));
    }

    /**
     * 删除设备服务下发日志
     */
    @Operation(summary = "删除设备服务下发日志")
    @SaCheckPermission("iot:log:remove")
    @Log(title = "设备服务下发日志", businessType = BusinessType.DELETE)
	@DeleteMapping("/{ids}")
    public AjaxResult remove(@PathVariable Long[] ids)
    {
        return toAjax(functionLogService.deleteFunctionLogByIds(ids));
    }
}
