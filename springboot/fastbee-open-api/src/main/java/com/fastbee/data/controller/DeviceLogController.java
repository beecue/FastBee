package com.fastbee.data.controller;

import com.fastbee.common.annotation.Log;
import com.fastbee.common.core.controller.BaseController;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.page.TableDataInfo;
import com.fastbee.common.enums.BusinessType;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.iot.domain.DeviceLog;
import com.fastbee.iot.model.HistoryModel;
import com.fastbee.iot.model.LogDeviceScope;
import com.fastbee.iot.service.IDeviceLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 设备日志Controller
 *
 * @author kerwincui
 * @date 2022-01-13
 */
@Tag(name = "设备日志模块")
@RestController
@RequestMapping("/iot/deviceLog")
public class DeviceLogController extends BaseController
{
    @Autowired
    private IDeviceLogService deviceLogService;
    @Autowired
    private IotDataAccessGuard dataAccessGuard;

    /**
     * 查询设备的监测数据
     */
    @Operation(summary = "查询设备的监测数据")
    @SaCheckPermission("iot:device:list")
    @GetMapping("/monitor")
    public TableDataInfo monitorList(DeviceLog deviceLog)
    {
        return readLogs(deviceLog, true);
    }

    /**
     * 查询设备日志列表
     */
    @Operation(summary = "查询设备日志列表")
    @SaCheckPermission("iot:device:list")
    @GetMapping("/list")
    public TableDataInfo list(DeviceLog deviceLog)
    {
        return readLogs(deviceLog, false);
    }

    private TableDataInfo readLogs(DeviceLog deviceLog, boolean monitor) {
        try {
            LogDeviceScope visible = dataAccessGuard.visibleLogDevices(deviceLog.getDeviceId());
            if (visible != null && visible.isEmpty()) {
                return getDataTable(List.of());
            }
            deviceLog.restrictToDevices(visible);
            if (monitor) {
                return getDataTable(deviceLogService.selectMonitorList(deviceLog));
            }
            startPage();
            return getDataTable(deviceLogService.selectDeviceLogList(deviceLog));
        } finally {
            clearPage();
        }
    }

    /**
     * 新增设备日志
     */
    @Operation(summary = "新增设备日志")
    @SaCheckPermission("iot:device:add")
    @Log(title = "设备日志", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody DeviceLog deviceLog)
    {
        return toAjax(deviceLogService.insertDeviceLog(deviceLog));
    }

}
