package com.fastbee.data.controller.datacenter;

import com.alibaba.fastjson2.JSONObject;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.StringUtils;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.iot.model.DataCenterParam;
import com.fastbee.iot.model.DeviceHistoryParam;
import com.fastbee.iot.model.ThingsModelLogCountVO;
import com.fastbee.iot.service.DataCenterService;
import org.springframework.web.bind.annotation.*;
import jakarta.annotation.Resource;
import java.util.List;
import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;




/**
 * @author fastb
 * @version 1.0
 * @description: 数据中心控制器
 * @date 2024-06-13 14:09
 */
@Tag(name = "数据中心管理")
@RestController
@RequestMapping("/data/center")
public class DataCenterController {

    @Resource
    private DataCenterService dataCenterService;
    @Resource
    private IotDataAccessGuard dataAccessGuard;

    /**
     * 查询设备物模型的历史数据
     * @param deviceHistoryParam 传参
     * @return com.fastbee.common.core.domain.AjaxResult
     */
    @Operation(summary = "查询设备的历史数据")
    @SaCheckPermission("dataCenter:history:list")
    @PostMapping("/deviceHistory")
    public AjaxResult deviceHistory(@RequestBody DeviceHistoryParam deviceHistoryParam)
    {
        if (StringUtils.isEmpty(deviceHistoryParam.getSerialNumber())) {
            return AjaxResult.error(MessageUtils.message("please.select.device"));
        }
        List<JSONObject> jsonObject = dataCenterService.deviceHistory(deviceHistoryParam,
                dataAccessGuard.visibleLogDevices(deviceHistoryParam.getDeviceId()));
        return AjaxResult.success(jsonObject);
    }

    /**
     * 统计设备物模型指令下发数量
     * @param dataCenterParam 传参
     * @return com.fastbee.common.core.domain.AjaxResult
     */
    @Operation(summary = "统计设备物模型指令下发数量")
    @SaCheckPermission("dataCenter:analysis:list")
    @GetMapping("/countThingsModelInvoke")
    public AjaxResult countThingsModelInvoke(DataCenterParam dataCenterParam)
    {
        if (StringUtils.isEmpty(dataCenterParam.getSerialNumber())) {
            return AjaxResult.error(MessageUtils.message("please.incoming.serialNumber"));
        }
        List<ThingsModelLogCountVO> list = dataCenterService.countThingsModelInvoke(dataCenterParam);
        return AjaxResult.success(list);
    }

}
