package com.fastbee.data.controller;

import java.util.List;
import jakarta.servlet.http.HttpServletResponse;

import com.fastbee.iot.domain.EventLog;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.iot.model.EventLogScope;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.fastbee.common.annotation.Log;
import com.fastbee.common.core.controller.BaseController;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.enums.BusinessType;
import com.fastbee.iot.service.IEventLogService;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.common.core.page.TableDataInfo;
import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 事件日志Controller
 * 
 * @author kerwincui
 * @date 2023-03-28
 */
@Tag(name = "事件日志")
@RestController
@RequestMapping("/iot/event")
public class EventLogController extends BaseController
{
    @Autowired
    private IEventLogService eventLogService;
    @Autowired
    private IotDataAccessGuard dataAccessGuard;

    private List<EventLog> readEvents(EventLog query, boolean page) {
        try {
            EventLogScope scope = dataAccessGuard.visibleEventDevices(query.getDeviceId());
            if (scope != null && scope.isEmpty()) {
                return List.of();
            }
            if (page) {
                startPage();
            }
            return eventLogService.selectEventLogList(query, scope);
        } finally {
            clearPage();
        }
    }

    /**
     * 查询事件日志列表
     */
    @Operation(summary = "查询事件日志列表")
    @SaCheckPermission("iot:event:list")
    @GetMapping("/list")
    public TableDataInfo list(EventLog eventLog)
    {
        return getDataTable(readEvents(eventLog, true));
    }

    /**
     * 导出事件日志列表
     */
    @Operation(summary = "导出事件日志列表")
    @SaCheckPermission("iot:event:export")
    @Log(title = "事件日志", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public void export(HttpServletResponse response, EventLog eventLog)
    {
        List<EventLog> list = readEvents(eventLog, false);
        ExcelUtil<EventLog> util = new ExcelUtil<EventLog>(EventLog.class);
        util.exportExcel(response, list, "事件日志数据");
    }

    /**
     * 获取事件日志详细信息
     */
    @Operation(summary = "获取事件日志详细信息")
    @SaCheckPermission("iot:event:query")
    @GetMapping(value = "/{logId}")
    public AjaxResult getInfo(@PathVariable("logId") Long logId,
                              @RequestParam(value = "deviceId", required = false) Long deviceId)
    {
        EventLogScope scope = dataAccessGuard.visibleEventDevices(deviceId);
        EventLog row = scope != null && scope.isEmpty() ? null : eventLogService.selectEventLogByLogId(logId, scope);
        return success(row);
    }

    /**
     * 新增事件日志
     */
    @Operation(summary = "新增事件日志")
    @SaCheckPermission("iot:event:add")
    @Log(title = "事件日志", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody EventLog eventLog)
    {
        return toAjax(eventLogService.insertEventLog(eventLog));
    }

    /**
     * 修改事件日志
     */
    @Operation(summary = "修改事件日志")
    @SaCheckPermission("iot:event:edit")
    @Log(title = "事件日志", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody EventLog eventLog)
    {
        return toAjax(eventLogService.updateEventLog(eventLog));
    }

    /**
     * 删除事件日志
     */
    @Operation(summary = "删除事件日志")
    @SaCheckPermission("iot:event:remove")
    @Log(title = "事件日志", businessType = BusinessType.DELETE)
	@DeleteMapping("/{logIds}")
    public AjaxResult remove(@PathVariable Long[] logIds)
    {
        return toAjax(eventLogService.deleteEventLogByLogIds(logIds));
    }
}
