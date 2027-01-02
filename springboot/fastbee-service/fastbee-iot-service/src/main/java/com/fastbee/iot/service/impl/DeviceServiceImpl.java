package com.fastbee.iot.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.dynamic.datasource.annotation.DSTransactional;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.constant.HttpStatus;
import com.fastbee.common.constant.ProductAuthConstant;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.entity.SysRole;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.core.redis.RedisKeyBuilder;
import com.fastbee.common.core.thingsModel.ThingsModelSimpleItem;
import com.fastbee.common.core.thingsModel.ThingsModelValuesInput;
import com.fastbee.common.enums.DataEnum;
import com.fastbee.common.enums.DeviceStatus;
import com.fastbee.common.enums.ThingsModelType;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.DateUtils;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.StringUtils;
import com.fastbee.common.utils.http.HttpUtils;
import com.fastbee.common.utils.ip.IpUtils;
import com.fastbee.common.utils.json.JsonUtils;
import com.fastbee.iot.domain.*;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.DeviceUserMapper;
import com.fastbee.iot.mapper.EventLogMapper;
import com.fastbee.iot.model.*;
import com.fastbee.iot.model.ThingsModelItem.Datatype;
import com.fastbee.iot.model.ThingsModelItem.EnumItem;
import com.fastbee.iot.model.ThingsModelItem.ThingsModel;
import com.fastbee.iot.model.ThingsModels.PropertyDto;
import com.fastbee.iot.model.ThingsModels.ThingsModelShadow;
import com.fastbee.iot.model.ThingsModels.ThingsModelValueItem;
import com.fastbee.iot.model.ThingsModels.ValueItem;
import com.fastbee.iot.model.dto.ThingsModelDTO;
import com.fastbee.iot.security.IotCredentialAccess;
import com.fastbee.iot.service.*;
import com.fastbee.iot.service.cache.IDeviceCache;
import com.fastbee.iot.tsdb.service.ILogService;
import com.fastbee.iot.tsdb.service.impl.MySqlLogServiceImpl;
import com.fastbee.iot.tsdb.service.impl.TdengineLogServiceImpl;
import com.fastbee.iot.tsdb.service.impl.IotDbLogService;
import com.fastbee.iot.tsdb.service.impl.InfluxLogService;
import com.baomidou.dynamic.datasource.tx.DsPropagation;
import com.baomidou.dynamic.datasource.tx.TransactionContext;
import org.springframework.aop.support.AopUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.fastbee.system.service.ISysUserService;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import jakarta.annotation.Resource;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.fastbee.common.utils.SecurityUtils.getLoginUser;

/**
 * 设备Service业务层处理
 *
 * @author kerwincui
 * @date 2021-12-16
 */
@Service
public class DeviceServiceImpl implements IDeviceService {
    private static final Logger log = LoggerFactory.getLogger(DeviceServiceImpl.class);

    @Autowired
    private DeviceMapper deviceMapper;
    @Autowired
    private DeviceUserMapper deviceUserMapper;
    @Autowired
    private ThingsModelServiceImpl thingsModelService;
    @Autowired
    private IToolService toolService;
    @Autowired
    private IProductService productService;
    @Autowired
    private ISysUserService userService;
    @Autowired
    private ILogService logService;
    @Autowired
    private RedisCache redisCache;
    @Resource
    @Lazy
    private IDeviceCache deviceCache;
    @Autowired
    private EventLogMapper eventLogMapper;
    @Resource
    private IFunctionLogService functionLogService;
    @Resource
    private IEventLogService eventLogService;
    @Resource
    private IProductAuthorizeService productAuthorizeService;
    @Value("${server.broker.port}")
    private Long brokerPort;


    /**
     * 查询设备
     *
     * @param deviceId 设备主键
     * @return 设备
     */
    @Override
    public Device selectDeviceByDeviceId(Long deviceId) {
        Device device = deviceMapper.selectDeviceByDeviceId(deviceId);
        List<ThingsModelValueItem> list = getCacheDeviceStatus(device.getProductId(), device.getSerialNumber());
        if (list != null && list.size() > 0) {
            // redis中获取设备状态（物模型值）
            device.setThingsModelValue(JSONObject.toJSONString(list));
        }

        /*查询子设备*/
        if (device != null) {
            Device subBo = new Device();
            subBo.setGwDevCode(device.getSerialNumber());
            List<Device> subDeviceList = deviceMapper.selectDeviceList(subBo);
            //获取子设备的首地址
            if (!CollectionUtils.isEmpty(subDeviceList)) {
                device.setSlaveId(subDeviceList.get(0).getSlaveId());
            }
            device.setSubDeviceList(subDeviceList);
        }
        return device;
    }

    /**
     * 查询设备统计信息
     *
     * @return 设备
     */
    @Override
    public DeviceStatistic selectDeviceStatistic() {
        Device device = new Device();
        SysUser user = getLoginUser().getUser();
        List<SysRole> roles = user.getRoles();
        for (int i = 0; i < roles.size(); i++) {
            if (roles.get(i).getRoleKey().equals("tenant")) {
                // 租户查看产品下所有设备
                device.setTenantId(user.getUserId());
            } else if (roles.get(i).getRoleKey().equals("general")) {
                // 用户查看自己设备
                device.setUserId(user.getUserId());
            }
        }
        // 获取设备、产品和告警数量
        DeviceStatistic statistic = deviceMapper.selectDeviceProductAlertCount(device);
        if (statistic == null) {
            statistic = new DeviceStatistic();
            return statistic;
        }
        // 获取属性、功能和事件
        DeviceStatistic thingsCount = logService.selectCategoryLogCount(device);
        if (thingsCount == null) {
            return statistic;
        }
        // 组合属性、功能、事件和监测数据
        statistic.setPropertyCount(thingsCount.getPropertyCount());
        statistic.setFunctionCount(thingsCount.getFunctionCount());
        statistic.setEventCount(thingsCount.getEventCount());
        statistic.setMonitorCount(thingsCount.getMonitorCount());
        return statistic;
    }

    /**
     * 根据设备编号查询设备
     *
     * @param serialNumber 设备主键
     * @return 设备
     */
    @Override
    public Device selectDeviceBySerialNumber(String serialNumber) {
        Device device = deviceMapper.selectDeviceBySerialNumber(serialNumber);
        if (device != null) {
            // redis中获取设备状态（物模型值）
            List<ThingsModelValueItem> list = getCacheDeviceStatus(device.getProductId(), device.getSerialNumber());
            if (list != null && list.size() > 0) {
                device.setThingsModelValue(JSONObject.toJSONString(list));
            }
        }
        return device;
    }

    /**
     * 根据设备编号查询简洁设备
     *
     * @param serialNumber 设备主键
     * @return 设备
     */
    @Override
    public Device selectShortDeviceBySerialNumber(String serialNumber) {
        Device device = deviceMapper.selectShortDeviceBySerialNumber(serialNumber);
        if (device != null) {
            // redis中获取设备状态（物模型值）
            List<ThingsModelValueItem> list = getCacheDeviceStatus(device.getProductId(), device.getSerialNumber());
            if (list != null && list.size() > 0) {
                device.setThingsModelValue(JSONObject.toJSONString(list));
            }
        }
        return device;
    }

    /**
     * 根据设备编号查询设备认证信息
     *
     * @param model 设备编号和产品ID
     * @return 设备
     */
    @Override
    public ProductAuthenticateModel selectProductAuthenticate(AuthenticateInputModel model) {
        return deviceMapper.selectProductAuthenticate(model);
    }



    @Override
    @DSTransactional
    public List<ThingsModelSimpleItem> reportDeviceThingsModelValue(ThingsModelValuesInput input, int type, boolean isShadow) {
        String key = RedisKeyBuilder.buildTSLVCacheKey(input.getProductId(), input.getDeviceNumber());
        Map<String, String> maps = new HashMap<String, String>();
        List<ThingsModelSimpleItem> list = new ArrayList<>();
        //属性存储集合
        List<DeviceLog> deviceLogList = new ArrayList<>();
        //指令存储集合
        List<FunctionLog> functionLogList = new ArrayList<>();
        for (ThingsModelSimpleItem item : input.getThingsModelValueRemarkItem()) {
            String identity = item.getId();
            Integer slaveId = input.getSlaveId() == null ? item.getSlaveId() : input.getSlaveId();
            String serialNumber = slaveId == null ? input.getDeviceNumber() : input.getDeviceNumber()+"_"+ slaveId;
            if (identity.startsWith("array_")) {
                identity = identity.substring(9);
            }
            // 查询redis中物模型
            identity = identity + (slaveId != null ? "#" + slaveId : "");
            PropertyDto dto = thingsModelService.getSingleThingModels(input.getProductId(), identity);
            if (null == dto) {
                continue;
            }
            String id = item.getId();
            String value = item.getValue();


            /* ★★★★★★★★★★★★★★★★★★★★★★  处理数据 - 开始 ★★★★★★★★★★★★★★★★★★★★★★*/
            String cacheValue = redisCache.getCacheMapValue(key, identity);
            ValueItem valueItem = JSON.parseObject(cacheValue, ValueItem.class);
            if (null == valueItem) {
                valueItem = new ValueItem(id,dto.getTempSlaveId(),id);
            }
            if (id.startsWith("array_")) {
                // 查询是否有缓存，如果没有先进行缓存
                if (!redisCache.containsKey(key)) {
                    Device device = this.selectDeviceBySerialNumber(input.getDeviceNumber());
                    this.selectDeviceByDeviceId(device.getDeviceId());
                }

                int index = Integer.parseInt(id.substring(6, 8));
                if (isShadow) {
                    String[] shadows = valueItem.getShadow().split(",");
                    shadows[index] = value;
                    valueItem.setShadow(String.join(",", shadows));
                } else {
                    // 设置值，获取数组值，然后替换其中元素
                    valueItem.setTs(DateUtils.getNowDate());
                    String[] values = valueItem.getValue().split(",");
                    values[index] = value;
                    valueItem.setValue(String.join(",", values));

                    String[] shadows = valueItem.getShadow().split(",");
                    shadows[index] = value;
                    valueItem.setShadow(String.join(",", shadows));
                }
                redisCache.setCacheMapValue(key,identity,JSONObject.toJSONString(valueItem));
                //maps.put(identity, JSONObject.toJSONString(valueItem));
            } else {
                if (isShadow) {
                    valueItem.setShadow(value);
                } else {
                    valueItem.setValue(value);
                    valueItem.setShadow(value);
                    valueItem.setTs(DateUtils.getNowDate());
                }
                maps.put(identity, JSONObject.toJSONString(valueItem));
            }
            /* ★★★★★★★★★★★★★★★★★★★★★★  处理数据 - 结束 ★★★★★★★★★★★★★★★★★★★★★★*/

            /*★★★★★★★★★★★★★★★★★★★★★★  存储数据 - 开始 ★★★★★★★★★★★★★★★★★★★★★★*/
                ThingsModelType modelType = ThingsModelType.getType(dto.getType());
                Device device = this.selectDeviceBySerialNumber(serialNumber);
                switch (modelType) {
                    case PROP:
                        if (1 == dto.getIsHistory()) {
                            DeviceLog deviceLog = new DeviceLog();
                            // 按当前设备落库，历史查询会在分页前按设备 ID 限定可见范围。
                            deviceLog.setDeviceId(device.getDeviceId());
                            deviceLog.setDeviceName(device.getDeviceName());
                            deviceLog.setSerialNumber(device.getSerialNumber());
                            deviceLog.setLogType(type);
                            // 1=影子模式，2=在线模式，3=其他
                            deviceLog.setMode(isShadow ? 1 : 2);
                            // 设备日志值
                            deviceLog.setLogValue(value);
                            deviceLog.setRemark(item.getRemark());
                            deviceLog.setIdentify(id);
                            deviceLog.setCreateTime(DateUtils.getNowDate());
                            deviceLog.setCreateBy(device.getCreateBy());
                            deviceLog.setUserId(device.getTenantId());
                            deviceLog.setUserName(device.getTenantName());
                            deviceLog.setTenantId(device.getTenantId());
                            deviceLog.setTenantName(device.getTenantName());
                            deviceLog.setModelName(dto.getName());
                            deviceLog.setIsMonitor(dto.getIsMonitor());
                            deviceLogList.add(deviceLog);
                        }
                        break;
                    case SERVICE:
                        if (1 == dto.getIsHistory()) {
                            FunctionLog function = new FunctionLog();
                            function.setCreateTime(DateUtils.getNowDate());
                            function.setFunValue(value);
                            function.setSerialNumber(input.getDeviceNumber());
                            function.setIdentify(id);
                            function.setShowValue(value);
                            // 属性获取
                            function.setFunType(2);
                            function.setUserId(device.getTenantId());
                            function.setCreateBy(device.getCreateBy());
                            function.setModelName(dto.getName());
                            functionLogList.add(function);
                        }
                        break;
                    case EVENT:
                        DeviceLog event = new DeviceLog();
                        event.setDeviceId(device.getDeviceId());
                        event.setDeviceName(device.getDeviceName());
                        event.setLogValue(value);
                        event.setSerialNumber(serialNumber);
                        event.setIdentify(id);
                        event.setLogType(3);
                        event.setIsMonitor(0);
                        event.setUserId(device.getTenantId());
                        event.setUserName(device.getTenantName());
                        event.setTenantId(device.getTenantId());
                        event.setTenantName(device.getTenantName());
                        event.setCreateTime(DateUtils.getNowDate());
                        event.setCreateBy(device.getCreateBy());
                        // 1=影子模式，2=在线模式，3=其他
                        event.setMode(2);
                        event.setModelName(dto.getName());
                        event.setRemark(item.getRemark());
                        deviceLogList.add(event);
                        break;
                }
            list.add(item);
        }
        redisCache.hashPutAll(key, maps);
        if (!CollectionUtils.isEmpty(functionLogList) && !isShadow) {
            functionLogService.insertBatch(functionLogList);
        }
        if (!CollectionUtils.isEmpty(deviceLogList) && !isShadow) {
            long baseTs = System.currentTimeMillis();
            for (int i = 0; i < deviceLogList.size(); i++) {
                // 每条间隔1毫秒，避免TDengine时间冲突
                deviceLogList.get(i).setTs(new Date(baseTs + i));
                logService.saveDeviceLog(deviceLogList.get(i));
            }
        }
        /* ★★★★★★★★★★★★★★★★★★★★★★  存储数据 - 结束 ★★★★★★★★★★★★★★★★★★★★★★*/
        return list;
    }

    /**
     * 查询设备列表
     *
     * @param device 设备
     * @return 设备
     */
    @Override
    public List<Device> selectDeviceList(Device device) {
        SysUser user = getLoginUser().getUser();
        List<SysRole> roles = user.getRoles();
        for (int i = 0; i < roles.size(); i++) {
            if (roles.get(i).getRoleKey().equals("tenant")) {
                // 租户查看产品下所有设备
                device.setTenantId(user.getUserId());
            } else if (roles.get(i).getRoleKey().equals("general")) {
                // 用户查看自己设备
                device.setUserId(user.getUserId());
            }
        }
        return deviceMapper.selectDeviceList(device);
    }

    /**
     * 查询未分配授权码设备列表
     *
     * @param device 设备
     * @return 设备
     */
    @Override
    public List<Device> selectUnAuthDeviceList(Device device) {
        SysUser user = getLoginUser().getUser();
        List<SysRole> roles = user.getRoles();
        for (int i = 0; i < roles.size(); i++) {
            if (roles.get(i).getRoleKey().equals("tenant")) {
                // 租户查看产品下所有设备
                device.setTenantId(user.getUserId());
            } else if (roles.get(i).getRoleKey().equals("general")) {
                // 用户查看自己设备
                device.setUserId(user.getUserId());
            }
        }
        return deviceMapper.selectUnAuthDeviceList(device);
    }

    /**
     * 查询分组可添加设备分页列表（分组用户与设备用户匹配）
     *
     * @param device 设备
     * @return 设备
     */
    @Override
    public List<Device> selectDeviceListByGroup(Device device) {
        SysUser user = getLoginUser().getUser();
        List<SysRole> roles = user.getRoles();
        for (int i = 0; i < roles.size(); i++) {
            if (roles.get(i).getRoleKey().equals("tenant")) {
                // 租户查看产品下所有设备
                device.setTenantId(user.getUserId());
            } else if (roles.get(i).getRoleKey().equals("general")) {
                // 用户查看自己设备
                device.setUserId(user.getUserId());
            }
        }
        return deviceMapper.selectDeviceListByGroup(device);
    }

    /**
     * 查询所有设备简短列表
     *
     * @return 设备
     */
    @Override
    public List<DeviceAllShortOutput> selectAllDeviceShortList() {
        Device device = new Device();
        SysUser user = getLoginUser().getUser();
        List<SysRole> roles = user.getRoles();
        for (SysRole role : roles) {
            if (role.getRoleKey().equals("tenant")) {
                // 租户查看产品下所有设备
                device.setTenantId(user.getUserId());
                break;
            } else if (role.getRoleKey().equals("general")) {
                // 用户查看自己设备
                device.setUserId(user.getUserId());
                break;
            }
        }
        return deviceMapper.selectAllDeviceShortList(device);
    }

    /**
     * 查询设备分页简短列表
     *
     * @param device 设备
     * @return 设备
     */
    @Override
    public List<DeviceShortOutput> selectDeviceShortList(Device device) {
        SysUser user = getLoginUser().getUser();
        List<SysRole> roles = user.getRoles();
        for (int i = 0; i < roles.size(); i++) {
            if (roles.get(i).getRoleKey().equals("tenant")) {
                // 租户查看产品下所有设备
                device.setTenantId(user.getUserId());
                break;
            } else if (roles.get(i).getRoleKey().equals("general")) {
                // 用户查看自己设备
                device.setUserId(user.getUserId());
                break;
            }
        }
        List<DeviceShortOutput> deviceList = deviceMapper.selectDeviceShortList(device);
        return deviceList;
    }

    /**
     * 查询设备
     *
     * @param deviceId 设备主键
     * @return 设备
     */
    @Override
    public DeviceShortOutput selectDeviceRunningStatusByDeviceId(Long deviceId, Integer slaveId) {
        DeviceShortOutput device = deviceMapper.selectDeviceRunningStatusByDeviceId(deviceId);
        JSONObject thingsModelObject = JSONObject.parseObject(thingsModelService.getCacheThingsModelByProductId(device.getProductId()));
        JSONArray properties = thingsModelObject.getJSONArray("properties");
        JSONArray functions = thingsModelObject.getJSONArray("functions");
        List<ThingsModelValueItem> thingsModelValueItems = getCacheDeviceStatus(device.getProductId(), device.getSerialNumber());
        // 物模型转换赋值
        List<ThingsModel> thingsList = new ArrayList<>();
        //判断一下properties 和 functions是否为空, 否则报空指针
        if (!CollectionUtils.isEmpty(properties)) {
            thingsList.addAll(convertJsonToThingsList(properties, thingsModelValueItems, 1));
        }
        if (!CollectionUtils.isEmpty(functions)) {
            thingsList.addAll(convertJsonToThingsList(functions, thingsModelValueItems, 2));
        }
        // 排序
        thingsList = thingsList.stream()
                .filter(model -> {
                    if (null != slaveId) {
                        return model.getSlaveId().intValue() == slaveId.intValue();
                    }
                    return true;
                })
                .sorted(Comparator.comparing(ThingsModel::getOrder).reversed()).collect(Collectors.toList());
        device.setThingsModels(thingsList);
        device.setThingsModelValue("");
        return device;
    }

    /**
     * 物模型基本类型转换赋值
     *
     * @param jsonArray
     * @param thingsModelValues
     * @param type
     * @return
     */
    @Async
    public List<ThingsModel> convertJsonToThingsList(JSONArray jsonArray, List<ThingsModelValueItem> thingsModelValues, Integer type) {
        List<ThingsModel> thingsModelList = new ArrayList<>();
        for (int i = 0; i < jsonArray.size(); i++) {
            ThingsModel thingsModel = new ThingsModel();
            JSONObject thingsJson = jsonArray.getJSONObject(i);
            JSONObject datatypeJson = thingsJson.getJSONObject("datatype");
            thingsModel.setId(thingsJson.getString("id"));
            thingsModel.setName(thingsJson.getString("name"));
            thingsModel.setIsMonitor(thingsJson.getInteger("isMonitor") == null ? 0 : thingsJson.getInteger("isMonitor"));
            thingsModel.setIsReadonly(thingsJson.getInteger("isReadonly") == null ? 0 : thingsJson.getInteger("isReadonly"));
            thingsModel.setIsChart(thingsJson.getInteger("isChart") == null ? 0 : thingsJson.getInteger("isChart"));
            thingsModel.setIsSharePerm(thingsJson.getInteger("isSharePerm") == null ? 0 : thingsJson.getInteger("isSharePerm"));
            thingsModel.setIsHistory(thingsJson.getInteger("isHistory") == null ? 0 : thingsJson.getInteger("isHistory"));
            thingsModel.setOrder(thingsJson.getInteger("order") == null ? 0 : thingsJson.getInteger("order"));
            thingsModel.setType(type);
            thingsModel.setSlaveId(thingsJson.getInteger("tempSlaveId"));
            thingsModel.setRegId(thingsJson.getString("regId"));
            // 获取value
            for (ThingsModelValueItem valueItem : thingsModelValues) {
                if (valueItem.getId().equals(thingsModel.getId()) || valueItem.getId().equals(thingsModel.getRegId())) {
                    thingsModel.setValue(valueItem.getValue());
                    thingsModel.setShadow(valueItem.getShadow());
                    thingsModel.setTs(valueItem.getTs());
                    break;
                }
            }
            // json转DataType(DataType赋值)
            Datatype dataType = convertJsonToDataType(datatypeJson, thingsModelValues, type, thingsModel.getId() + "_");
            thingsModel.setDatatype(dataType);
            if (JsonUtils.isJson(thingsModel.getValue())){
                JSONObject jsonObject = JSONObject.parseObject(thingsModel.getValue());
                for (EnumItem enumItem : dataType.getEnumList()) {
                    ThingsModel model = new ThingsModel();
                    BeanUtils.copyProperties(thingsModel,model);
                    String val = jsonObject.getString(enumItem.getValue());
                    model.setValue(val);
                    model.setName(enumItem.getValue());
                    thingsModelList.add(model);
                }
            }else {
                // 物模型项添加到集合
                thingsModelList.add(thingsModel);
            }
        }
        return thingsModelList;
    }

    /**
     * 物模型DataType转换
     *
     * @param datatypeJson
     * @param thingsModelValues
     * @param type
     * @param parentIdentifier  上级标识符
     * @return
     */
    private Datatype convertJsonToDataType(JSONObject datatypeJson, List<ThingsModelValueItem> thingsModelValues, Integer type, String parentIdentifier) {
        Datatype dataType = new Datatype();
        //有些物模型数据定义为空的情况兼容
        if (datatypeJson == null) {
            return dataType;
        }
        dataType.setType(datatypeJson.getString("type"));
        if (dataType.getType().equals("decimal")) {
            dataType.setMax(datatypeJson.getBigDecimal("max"));
            dataType.setMin(datatypeJson.getBigDecimal("min"));
            dataType.setStep(datatypeJson.getBigDecimal("step"));
            dataType.setUnit(datatypeJson.getString("unit"));
        } else if (dataType.getType().equals("integer")) {
            dataType.setMax(datatypeJson.getBigDecimal("max"));
            dataType.setMin(datatypeJson.getBigDecimal("min"));
            dataType.setStep(datatypeJson.getBigDecimal("step"));
            dataType.setUnit(datatypeJson.getString("unit"));
        } else if (dataType.getType().equals("bool")) {
            dataType.setFalseText(datatypeJson.getString("falseText"));
            dataType.setTrueText(datatypeJson.getString("trueText"));
        } else if (dataType.getType().equals("string")) {
            dataType.setMaxLength(datatypeJson.getInteger("maxLength"));
        } else if (dataType.getType().equals("enum")) {
            List<EnumItem> enumItemList = JSON.parseArray(datatypeJson.getString("enumList"), EnumItem.class);
            dataType.setEnumList(enumItemList);
            dataType.setShowWay(datatypeJson.getString("showWay"));
        } else if (dataType.getType().equals("object")) {
            JSONArray jsonArray = JSON.parseArray(datatypeJson.getString("params"));
            // 物模型值过滤（parentId_开头）
            thingsModelValues = thingsModelValues.stream().filter(x -> x.getId().startsWith(parentIdentifier)).collect(Collectors.toList());
            List<ThingsModel> thingsList = convertJsonToThingsList(jsonArray, thingsModelValues, type);
            // 排序
            thingsList = thingsList.stream().sorted(Comparator.comparing(ThingsModel::getOrder).reversed()).collect(Collectors.toList());
            dataType.setParams(thingsList);
        } else if (dataType.getType().equals("array")) {
            dataType.setArrayType(datatypeJson.getString("arrayType"));
            dataType.setArrayCount(datatypeJson.getInteger("arrayCount"));
            if ("object".equals(dataType.getArrayType())) {
                // 对象数组
                JSONArray jsonArray = datatypeJson.getJSONArray("params");
                // 物模型值过滤（parentId_开头）
                thingsModelValues = thingsModelValues.stream().filter(x -> x.getId().startsWith(parentIdentifier)).collect(Collectors.toList());
                List<ThingsModel> thingsList = convertJsonToThingsList(jsonArray, thingsModelValues, type);
                // 排序
                thingsList = thingsList.stream().sorted(Comparator.comparing(ThingsModel::getOrder).reversed()).collect(Collectors.toList());
                // 数组类型物模型里面对象赋值
                List<ThingsModel>[] arrayParams = new List[dataType.getArrayCount()];
                for (int i = 0; i < dataType.getArrayCount(); i++) {
                    List<ThingsModel> thingsModels = new ArrayList<>();
                    for (int j = 0; j < thingsList.size(); j++) {
                        ThingsModel thingsModel = new ThingsModel();
                        BeanUtils.copyProperties(thingsList.get(j), thingsModel);
                        String shadow = thingsList.get(j).getShadow();
                        if (StringUtils.isNotEmpty(shadow) && !shadow.equals("")) {
                            String[] shadows = shadow.split(",");
                            if(i+1 > shadows.length){
                                // 解决产品取消发布，增加数组长度导致设备影子和值赋值失败
                                thingsModel.setShadow(" ");
                            }else{
                                thingsModel.setShadow(shadows[i]);
                            }
                        }
                        String value = thingsList.get(j).getValue();
                        if (StringUtils.isNotEmpty(value) && !value.equals("")) {
                            String[] values = value.split(",");
                            if(i+1 > values.length){
                                thingsModel.setValue(" ");
                            }else{
                                thingsModel.setValue(values[i]);
                            }
                        }
                        thingsModels.add(thingsModel);
                    }
                    arrayParams[i] = thingsModels;
                }
                dataType.setArrayParams(arrayParams);
            }
        }
        return dataType;
    }

    /**
     * 新增设备
     *
     * @param device 设备
     * @return 结果
     */
    @Override
    @DSTransactional
    public Device insertDevice(Device device) {
        // 设备编号唯一检查
        Device existDevice = deviceMapper.selectDeviceBySerialNumber(device.getSerialNumber());
        if (existDevice != null) {
            throw new ServiceException(MessageUtils.message("device.insert.fail.device.number.already.exist", device.getSerialNumber()));
        }
        SysUser sysUser = getLoginUser().getUser();
        //添加设备
        device.setCreateTime(DateUtils.getNowDate());
        device.setUserId(sysUser.getUserId());
        device.setUserName(sysUser.getUserName());
        device.setRssi(0);

        // 设置租户
        Product product = requireAvailableProduct(device.getProductId(), sysUser);
        product = checkRegistration(device.getSerialNumber(), product, sysUser, sysUser.getUserId(), null, true,
                deviceMapper.lockSipBindings(device.getSerialNumber()));
        device.setDelFlag("0");
        device.setTenantId(product.getTenantId());
        device.setTenantName(product.getTenantName());
        device.setProductName(product.getProductName());
        device.setImgUrl(product.getImgUrl());
        // 随机经纬度和地址
        SysUser user = getLoginUser().getUser();
        device.setNetworkIp(user.getLoginIp());
        //setLocation(user.getLoginIp(), device);

        requireDeviceWrite(deviceMapper.insertDevice(device) == 1 && device.getDeviceId() != null && device.getDeviceId() > 0);
        // 添加设备用户
        DeviceUser deviceUser = new DeviceUser();
        deviceUser.setUserId(sysUser.getUserId());
        deviceUser.setUserName(sysUser.getUserName());
        deviceUser.setPhonenumber(sysUser.getPhonenumber());
        deviceUser.setDeviceId(device.getDeviceId());
        deviceUser.setDeviceName(device.getDeviceName());
        deviceUser.setTenantId(product.getTenantId());
        deviceUser.setTenantName(product.getTenantName());
        deviceUser.setIsOwner(1);
        deviceUser.setCreateTime(DateUtils.getNowDate());
        requireDeviceWrite(deviceUserMapper.insertDeviceUser(deviceUser) == 1);

        // redis缓存设备默认状态（物模型值）
        cacheDeviceStatus(device.getProductId(), device.getSerialNumber());

        // 返回设备信息
        List<ThingsModelValueItem> list = getCacheDeviceStatus(device.getProductId(), device.getSerialNumber());
        if (list != null && list.size() > 0) {
            device.setThingsModelValue(JSONObject.toJSONString(list));
        }
        /*查询子设备*/
        Device subBo = new Device();
        subBo.setGwDevCode(device.getSerialNumber());
        List<Device> subDeviceList = deviceMapper.selectDeviceList(subBo);
        //获取子设备的首地址
        if (!CollectionUtils.isEmpty(subDeviceList)) {
            device.setSlaveId(subDeviceList.get(0).getSlaveId());
        }
        device.setSubDeviceList(subDeviceList);
        return device;
    }

    /**
     * 设备关联用户
     *
     * @param deviceRelateUserInput
     * @return 结果
     */
    @Override
    @DSTransactional
    public AjaxResult deviceRelateUser(DeviceRelateUserInput deviceRelateUserInput) {
        SysUser operator = getLoginUser().getUser();
        SysUser sysUser = userService.selectUserById(deviceRelateUserInput.getUserId());
        if (sysUser == null) {
            throw new ServiceException(MessageUtils.message("device.user.id.null"));
        }
        for (DeviceNumberAndProductId item : deviceRelateUserInput.getDeviceNumberAndProductIds()) {
            Device existDevice = deviceMapper.selectDeviceBySerialNumber(item.getDeviceNumber());
            if (existDevice != null) {
                if (!IotCredentialAccess.canManageDevice(operator, existDevice)) {
                    throw new ServiceException(MessageUtils.message("r09.device.owner.forbidden"));
                }
                if (sysUser.getUserId().equals(existDevice.getUserId())) {
                    throw new ServiceException(MessageUtils.message("now.user.belong.device.can.not.repeat.share", existDevice.getSerialNumber()));
                }
                if (deviceMapper.transferDeviceOwner(existDevice, sysUser.getUserId(), sysUser.getUserName()) != 1) {
                    throw new ServiceException(MessageUtils.message("r09.device.owner.changed"));
                }
                // 归属更新成功后再替换设备用户关系
                deviceUserMapper.deleteDeviceUserByDeviceId(new UserIdDeviceIdModel(null, existDevice.getDeviceId()));
                // 添加新的设备用户
                DeviceUser deviceUser = new DeviceUser();
                deviceUser.setUserId(sysUser.getUserId());
                deviceUser.setUserName(sysUser.getUserName());
                deviceUser.setPhonenumber(sysUser.getPhonenumber());
                deviceUser.setDeviceId(existDevice.getDeviceId());
                deviceUser.setDeviceName(existDevice.getDeviceName());
                deviceUser.setTenantId(existDevice.getTenantId());
                deviceUser.setTenantName(existDevice.getTenantName());
                deviceUser.setIsOwner(1);
                deviceUser.setCreateTime(DateUtils.getNowDate());
                if (deviceUserMapper.insertDeviceUser(deviceUser) != 1) {
                    throw new ServiceException(MessageUtils.message("r09.device.owner.save.failed"));
                }
            } else {
                Product product = requireAvailableProduct(item.getProductId(), operator);
                if (!operator.getUserId().equals(sysUser.getUserId())
                        && !IotCredentialAccess.canManageProduct(operator, product)) {
                    throw new ServiceException(MessageUtils.message("r09.device.product.owner.forbidden"));
                }
                int result = insertDeviceAuto(item.getDeviceNumber(), sysUser.getUserId(), product.getProductId());
                if (result == 0) {
                    throw new ServiceException(MessageUtils.message("device.not.exist.add.fail.please.check.product.id.is.correct"));
                }
            }
        }
        return AjaxResult.success(MessageUtils.message("device.add.success"));
    }

    /**
     * 设备认证后自动添加设备
     *
     * @return 结果
     */
    @Override
    @DSTransactional
    public int insertDeviceAuto(String serialNumber, Long userId, Long productId) {
        // 设备编号唯一检查
        int count = deviceMapper.selectDeviceCountBySerialNumber(serialNumber);
        if (count != 0) {
            log.error("设备编号：" + serialNumber + "已经存在了，新增设备失败");
            return 0;
        }
        Device device = new Device();
        device.setSerialNumber(serialNumber);
        SysUser user = userService.selectUserById(userId);
        device.setUserId(userId);
        device.setUserName(user.getUserName());
        device.setFirmwareVersion(BigDecimal.valueOf(1.0));
        // 设备状态（1-未激活，2-禁用，3-在线，4-离线）
        device.setStatus(3);
        device.setActiveTime(DateUtils.getNowDate());
        device.setIsShadow(0);
        device.setRssi(0);
        // 1-自动定位，2-设备定位，3-自定义位置
        device.setLocationWay(1);
        device.setCreateTime(DateUtils.getNowDate());
        // 随机位置
        device.setLongitude(BigDecimal.valueOf(116.23 - (Math.random() * 15)));
        device.setLatitude(BigDecimal.valueOf(39.54 - (Math.random() * 15)));
        device.setNetworkAddress("中国");
        device.setNetworkIp("127.0.0.1");
        // 设置租户
        Product product = productService.selectProductByProductId(productId);
        if (product == null) {
            log.error("自动添加设备时，根据产品ID查找不到对应产品");
            return 0;
        }
        // 认证自动建档也不可占用其他用户、产品或租户已预留的编号。
        product = checkRegistration(serialNumber, product, user, userId, null, false,
                deviceMapper.lockSipBindings(serialNumber));
        int random = (int) (Math.random() * (90)) + 10;
        device.setDeviceName(product.getProductName() + random);
        device.setTenantId(product.getTenantId());
        device.setTenantName(product.getTenantName());
        device.setImgUrl(product.getImgUrl());
        device.setProductId(product.getProductId());
        device.setProductName(product.getProductName());
        requireDeviceWrite(deviceMapper.insertDevice(device) == 1 && device.getDeviceId() != null && device.getDeviceId() > 0);

        // 缓存设备状态
        cacheDeviceStatus(device.getProductId(), device.getSerialNumber());

        // 添加设备用户
        DeviceUser deviceUser = new DeviceUser();
        deviceUser.setUserId(userId);
        deviceUser.setUserName(user.getUserName());
        deviceUser.setPhonenumber(user.getPhonenumber());
        deviceUser.setDeviceId(device.getDeviceId());
        deviceUser.setDeviceName(device.getDeviceName());
        deviceUser.setTenantId(product.getTenantId());
        deviceUser.setTenantName(product.getTenantName());
        deviceUser.setIsOwner(1);
        requireDeviceWrite(deviceUserMapper.insertDeviceUser(deviceUser) == 1);
        return 1;
    }

    /**
     * 获取用户操作设备的影子值
     *
     * @param device
     * @return
     */
    @Override
    public ThingsModelShadow getDeviceShadowThingsModel(Device device) {
        // 物模型值
        List<ThingsModelValueItem> thingsModelValueItems = getCacheDeviceStatus(device.getProductId(), device.getSerialNumber());
        ThingsModelShadow shadow = new ThingsModelShadow();
        // 查询出设置的影子值
        List<ThingsModelValueItem> shadowList = new ArrayList<>();
        for (ThingsModelValueItem item : thingsModelValueItems) {
            if (!item.getValue().equals(item.getShadow()) && !item.getShadow().equals("")) {
                //处理id
                String id = item.getId();
                //modbus类型
                if (id.contains("#")) {
                    id = id.split("#")[0];
                    ThingsModelSimpleItem shaowItem = new ThingsModelSimpleItem(id, item.getShadow(), item.getTempSlaveId(), "");
                    shadow.getProperties().add(shaowItem);
                } else if (item.getShadow().contains(",")) {
                    String[] shadows = item.getShadow().split(",");
                    String[] values = item.getValue().split(",");
                    for (int i = 0; i < shadows.length; i++) {
                        String value = values[i];
                        String shaVal = shadows[i];
                        if (!shaVal.equals(value)) {
                            id = "array_0" + i + "_" + id;
                            ThingsModelSimpleItem shaowItem = new ThingsModelSimpleItem(id, shaVal, "");
                            shadow.getProperties().add(shaowItem);
                        }
                    }
                } else {
                    ThingsModelSimpleItem shaowItem = new ThingsModelSimpleItem(id, item.getShadow(), "");
                    shadow.getProperties().add(shaowItem);
                }
            }
        }
        return shadow;
    }


    /**
     * 修改设备
     *
     * @param device 设备
     * @return 结果
     */
    @Override
    @DSTransactional
    public AjaxResult updateDevice(Device device) {
        // 设备编号唯一检查
        Device oldDevice = deviceMapper.selectDeviceByDeviceId(device.getDeviceId());
        if (oldDevice == null) {
            throw new ServiceException(MessageUtils.message("r09.device.missing"));
        }
        if (device.getSerialNumber() == null || device.getSerialNumber().isBlank()) {
            device.setSerialNumber(oldDevice.getSerialNumber());
        }
        if (!oldDevice.getSerialNumber().equals(device.getSerialNumber())) {
            Device existDevice = deviceMapper.selectDeviceBySerialNumber(device.getSerialNumber());
            if (existDevice != null) {
                log.error("设备编号：" + device.getSerialNumber() + " 已经存在，新增设备失败");
                return AjaxResult.error(MessageUtils.message("r09.device.serial.duplicate", device.getSerialNumber()), 0);
            }
        }
        device.setUpdateTime(DateUtils.getNowDate());
        // 所有者只能走设备关联流程变更，租户归属只能由产品决定。
        device.setUserId(null);
        device.setUserName(null);
        device.setTenantId(null);
        device.setTenantName(null);
        // 重新锁定当前设备。请求中的未激活状态不能赋予修改标识或产品的权限。
        Device locked = deviceMapper.lockDeviceForEdit(device.getDeviceId());
        requireDeviceWrite(locked != null && Objects.equals(locked.getSerialNumber(), oldDevice.getSerialNumber())
                && Objects.equals(locked.getProductId(), oldDevice.getProductId())
                && Objects.equals(locked.getUserId(), oldDevice.getUserId())
                && Objects.equals(locked.getTenantId(), oldDevice.getTenantId()));
        boolean inactive = Integer.valueOf(1).equals(locked.getStatus());
        boolean changeNumber = !locked.getSerialNumber().equals(device.getSerialNumber());
        boolean changeProduct = device.getProductId() != null && !device.getProductId().equals(locked.getProductId());
        Long productId = changeProduct ? device.getProductId() : locked.getProductId();
        if (changeNumber || changeProduct) {
            requireDeviceWrite(inactive && (device.getStatus() == null || Integer.valueOf(1).equals(device.getStatus())));
        }
        // 状态 1、3 由建档与设备链维护。普通编辑只写明确的禁用及重新启用转换。
        Integer requested = device.getStatus();
        Integer currentStatus = locked.getStatus();
        requireDeviceWrite(currentStatus != null && currentStatus >= 1 && currentStatus <= 4);
        boolean disable = Integer.valueOf(2).equals(requested) && (currentStatus == 3 || currentStatus == 4);
        boolean enable = Integer.valueOf(4).equals(requested) && currentStatus == 2;
        if (!disable && !enable) {
            device.setStatus(null);
        }
        Product nextProduct = null;
        if (changeProduct || changeNumber) {
            requireDeviceWrite(IotCredentialAccess.hasMatchingOwner(locked,
                    deviceUserMapper.lockDeviceOwners(locked.getDeviceId())));
        }
        device.setProductId(null);
        device.setProductName(null);
        device.setDelFlag(null);
        List<DeviceMapper.SipBinding> bindings = inactive
                ? deviceMapper.lockSipBindings(device.getSerialNumber()) : List.of();
        if (inactive && (changeNumber || changeProduct || !bindings.isEmpty())) {
            requireDeviceWrite(changeProduct || (locked.getTenantId() != null && locked.getTenantId() > 0));
            SysUser user = getLoginUser().getUser();
            if ((changeNumber || changeProduct) && !IotCredentialAccess.canManageDevice(user, locked)) {
                throw new ServiceException(MessageUtils.message("r09.device.product.forbidden"));
            }
            // 不迁移已有通道。原号已有绑定时，即使新号可用也不能把旧通道留给下一台设备。
            if (changeNumber) {
                requireDeviceWrite(deviceMapper.lockSipBindings(locked.getSerialNumber()).isEmpty());
            }
            Product product = requireAvailableProduct(productId, user);
            product = checkRegistration(device.getSerialNumber(), product, user, locked.getUserId(),
                    changeProduct ? null : locked.getTenantId(), changeProduct || changeNumber, bindings);
            if (changeProduct) {
                requireDeviceWrite(productId.equals(product.getProductId())
                        && product.getTenantId() != null && product.getTenantId() > 0);
                nextProduct = product;
                device.setProductId(productId);
                device.setProductName(product.getProductName());
                device.setTenantId(product.getTenantId());
                device.setTenantName(product.getTenantName());
            }
        }
        requireDeviceWrite(deviceMapper.updateDevice(device) == 1);
        if (nextProduct != null && !locked.getTenantId().equals(nextProduct.getTenantId())) {
            requireDeviceWrite(deviceUserMapper.moveOwnerTenant(locked, nextProduct) == 1);
        }
        if (changeProduct || changeNumber) {
            // 同一事务内复读两方。写入数或归属不符必须抛错，不能以失败回执代替事务回退。
            Device persisted = deviceMapper.lockDeviceForEdit(locked.getDeviceId());
            Long tenant = nextProduct == null ? locked.getTenantId() : nextProduct.getTenantId();
            requireDeviceWrite(persisted != null && locked.getDeviceId().equals(persisted.getDeviceId())
                    && locked.getUserId().equals(persisted.getUserId()) && tenant.equals(persisted.getTenantId())
                    && productId.equals(persisted.getProductId()) && device.getSerialNumber().equals(persisted.getSerialNumber())
                    && IotCredentialAccess.hasMatchingOwner(persisted, deviceUserMapper.lockDeviceOwners(locked.getDeviceId())));
        }
        if (inactive) {
            cacheDeviceStatus(productId, device.getSerialNumber());
        }
        // 更新前设备状态为禁用，启用后状态默认为离线，满足时下发获取设备最新状态指令
        if (Integer.valueOf(2).equals(locked.getStatus()) && Integer.valueOf(4).equals(device.getStatus())) {
            // 发布设备信息，设备收到该消息后上报最新状态
            // emqxService.publishInfo(oldDevice.getProductId(), oldDevice.getSerialNumber());
        }
        return AjaxResult.success(MessageUtils.message("r09.device.updated"), 1);
    }

    private static void requireDeviceWrite(boolean valid) {
        if (!valid) {
            throw new ServiceException(MessageUtils.message("operate.fail"));
        }
    }

    /** 以通道实际行作为预留证据。新建取当前用户，编辑取设备已有用户，不接受客户端归属。 */
    private Product checkRegistration(String serial, Product product, SysUser user, Long owner,
                                      Long existingTenant, boolean newChoice, List<DeviceMapper.SipBinding> rows) {
        requireDeviceWrite(serial != null && !serial.isBlank() && product.getProductId() != null);
        if (rows.isEmpty() && !(newChoice && Integer.valueOf(3).equals(product.getDeviceType()))) {
            // 普通设备和无通道的历史资料编辑保留既有规则。
            return product;
        }
        Product current = deviceMapper.lockBindingProduct(product.getProductId());
        requireDeviceWrite(current != null && product.getProductId().equals(current.getProductId())
                && Objects.equals(product.getTenantId(), current.getTenantId())
                && Objects.equals(product.getDeviceType(), current.getDeviceType()));
        requireDeviceWrite(IotCredentialAccess.canUsePublishedVideo(user, current)
                && owner != null && owner > 0
                && (existingTenant == null || existingTenant.equals(current.getTenantId())));
        Set<String> channels = new HashSet<>();
        for (DeviceMapper.SipBinding row : rows) {
            requireDeviceWrite(row.id() != null && row.id() > 0 && "0".equals(row.delFlag())
                    && serial.equals(row.deviceSipId()) && row.channelSipId() != null
                    && !row.channelSipId().isBlank() && channels.add(row.channelSipId())
                    && current.getProductId().equals(row.productId()) && current.getTenantId().equals(row.tenantId())
                    && owner.equals(row.userId()));
        }
        return current;
    }

    private Product requireAvailableProduct(Long productId, SysUser user) {
        Product product = productId == null ? null : productService.selectProductByProductId(productId);
        if (product == null || !IotCredentialAccess.canUseProduct(user, product)) {
            throw new ServiceException(MessageUtils.message("r09.product.unavailable"));
        }
        return product;
    }

    /**
     * 生成设备唯一编号
     *
     * @return 结果
     */
    @Override
    public String generationDeviceNum(Integer type) {
        // 设备编号：D + userId + 15位随机字母和数字
        SysUser user = getLoginUser().getUser();
        String number;
        //Hex随机字符串
        if (type == 3){
            number = toolService.generateRandomHex(12);
        }else {
            number = "D" + user.getUserId().toString() + toolService.getStringRandom(10);
        }
        int count = deviceMapper.getDeviceNumCount(number);
        if (count == 0) {
            return number;
        } else {
            generationDeviceNum(type);
        }
        return "";
    }

    private boolean sameSipTarget(Device observed, Device locked) {
        return locked != null && observed.getDeviceId().equals(locked.getDeviceId())
                && observed.getSerialNumber().equals(locked.getSerialNumber())
                && observed.getProductId().equals(locked.getProductId())
                && observed.getTenantId().equals(locked.getTenantId())
                && observed.getUserId().equals(locked.getUserId());
    }

    /** 在同一关系库事务内更新本设备及事件或待发快照。异常必须越过服务事务边界。 */
    @Override
    @DSTransactional(rollbackFor = Exception.class)
    public boolean confirmSipRegistration(Device observed, String ipAddress) {
        if (observed == null || observed.getDeviceId() == null || observed.getDeviceId() <= 0
                || StringUtils.isBlank(observed.getSerialNumber()) || observed.getStatus() == null
                || observed.getProductId() == null || observed.getProductId() <= 0
                || observed.getTenantId() == null || observed.getTenantId() <= 0
                || observed.getUserId() == null || observed.getUserId() <= 0) {
            return false;
        }
        int original = observed.getStatus();
        if (original != 1 && original != 4 && original != 3) {
            return false;
        }
        Device locked = deviceMapper.lockSipRegistration(observed.getDeviceId());
        if (!sameSipTarget(observed, locked) || !observed.getStatus().equals(locked.getStatus())) {
            return false;
        }
        List<DeviceMapper.SipBinding> rows = deviceMapper.lockSipBindings(locked.getSerialNumber());
        if (rows == null || rows.isEmpty()) {
            return false;
        }
        Set<String> numbers = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (DeviceMapper.SipBinding row : rows) {
            if (row == null || row.id() == null || row.id() <= 0 || !ids.add(row.id())
                    || !"0".equals(row.delFlag()) || !locked.getSerialNumber().equals(row.deviceSipId())
                    || StringUtils.isBlank(row.channelSipId()) || !numbers.add(row.channelSipId())
                    || !locked.getProductId().equals(row.productId()) || !locked.getUserId().equals(row.userId())
                    || !locked.getTenantId().equals(row.tenantId())) {
                return false;
            }
        }
        if (original == 3) {
            return true;
        }
        requireDeviceWrite(deviceMapper.markSipOnline(locked, StringUtils.isBlank(ipAddress) ? null : ipAddress) == 1);
        Device stored = deviceMapper.lockSipRegistration(locked.getDeviceId());
        requireDeviceWrite(sameSipTarget(locked, stored) && Integer.valueOf(3).equals(stored.getStatus()));

        EventLog event = sipStatusEvent(stored, true);
        // 与目标行使用同一关系库。不得提前向外部时序库或控制台声明上线成功。
        String store = sipLogStore();
        if ("mysql".equals(store)) {
            requireDeviceWrite(eventLogMapper.insertEventLog(event) == 1);
        } else {
            // 原 TDengine 使用编号构造子表名，无法安全表示的目标不得交给动态表名。
            requireDeviceWrite(!"taos".equals(store) || event.getSerialNumber().matches("[A-Za-z0-9_]{1,50}"));
            requireDeviceWrite(DeviceMapper.validSipDelivery(store, "P", null));
            requireDeviceWrite(deviceMapper.queueSipOnline(store, event) == 1);
        }
        return true;
    }

    private static EventLog sipStatusEvent(Device stored, boolean online) {
        EventLog event = new EventLog();
        event.setDeviceId(stored.getDeviceId());
        event.setDeviceName(stored.getDeviceName());
        event.setSerialNumber(stored.getSerialNumber());
        event.setTenantId(stored.getTenantId());
        event.setTenantName(stored.getTenantName());
        event.setUserId(stored.getUserId());
        event.setUserName(stored.getUserName());
        event.setCreateTime(DateUtils.getNowDate());
        event.setIsMonitor(0);
        event.setMode(3);
        event.setLogType(online ? 5 : 6);
        event.setIdentify(online ? "online" : "offline");
        event.setLogValue(online ? "1" : "0");
        event.setRemark(online ? "设备上线" : "设备离线");
        return event;
    }

    @Override
    @DSTransactional(propagation = DsPropagation.MANDATORY, rollbackFor = Exception.class)
    public void unregisterSipDevice(Device device) {
        // 与超时离线一致，外置日志无法提供同一事务的写入回执。
        requireDeviceWrite(TransactionContext.getXID() != null && Integer.valueOf(3).equals(device.getStatus())
                && "mysql".equals(sipLogStore()));
        requireDeviceWrite(deviceMapper.markSipOffline(device) == 1);
        Device stored = deviceMapper.lockSipRegistration(device.getDeviceId());
        requireDeviceWrite(sameSipTarget(device, stored) && Integer.valueOf(4).equals(stored.getStatus()));
        requireDeviceWrite(eventLogMapper.insertEventLog(sipStatusEvent(stored, false)) == 1);
    }

    /** 以实际选中的日志实现为准。不把未知实现回落到 MySQL。 */
    private String sipLogStore() {
        Class<?> type = AopUtils.getTargetClass(logService);
        if (type == MySqlLogServiceImpl.class) return "mysql";
        if (type == TdengineLogServiceImpl.class) return "taos";
        if (type == IotDbLogService.class) return "iotdb";
        if (type == InfluxLogService.class) return "influx";
        throw new IllegalStateException("无法确认 SIP 日志存储");
    }

    @Override
    public void dispatchPendingSipOnline(Long deviceId) {
        String store = sipLogStore();
        if ("mysql".equals(store)) {
            return;
        }
        // 必须读已提交的本地快照。领取独立提交成功后，才可跨库发送。
        if (TransactionContext.getXID() != null || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("SIP 日志须在事务外投递");
        }
        for (DeviceLog snapshot : deviceMapper.pendingSipOnline(store, deviceId)) {
            Long id = snapshot.getLogId();
            String ticket = UUID.randomUUID().toString();
            requireDeviceWrite(id != null && id > 0 && DeviceMapper.validSipDelivery(store, "I", ticket));
            if (deviceMapper.claimSipOnline(store, id, ticket) != 1) {
                continue;
            }
            try {
                // 队列主键不作为外部日志 ID。原适配器继续生成自身的 ID 和时间字段。
                snapshot.setLogId(null);
                snapshot.setIsMonitor(0);
                snapshot.setMode(3);
                snapshot.setLogType(5);
                snapshot.setIdentify("online");
                snapshot.setLogValue("1");
                snapshot.setRemark("设备上线");
                if (logService.saveDeviceLog(snapshot) != 1
                        || !DeviceMapper.validSipDelivery(store, "D", ticket)
                        || deviceMapper.acknowledgeSipOnline(store, id, ticket) != 1) {
                    log.warn("SIP 上线日志待核对，投递序号 {}", id);
                }
            } catch (RuntimeException e) {
                // 外置实现没有统一幂等键。保留 I 和本次领取标识，禁止普通补发路径再投。
                log.warn("SIP 上线日志结果不明，投递序号 {}", id);
            }
        }
    }

    /**
     * @param device 设备状态和定位更新
     * @return 结果
     */
    @Override
    @DSTransactional
    public int updateDeviceStatusAndLocation(Device device, String ipAddress) {
        return updateDeviceStatusAndLocation(device, ipAddress, false);
    }

    @Override
    @DSTransactional(propagation = DsPropagation.MANDATORY, rollbackFor = Exception.class)
    public int expireSipDevice(Device device) {
        // 外置日志没有本次事务的完成回执，不能据返回行数推定已投递。
        if (TransactionContext.getXID() == null || !Integer.valueOf(3).equals(device.getStatus())
                || !"mysql".equals(sipLogStore())) {
            throw new IllegalStateException("SIP 离线状态或日志事务不可确认");
        }
        device.setStatus(4);
        return updateDeviceStatusAndLocation(device, "", true);
    }

    private int updateDeviceStatusAndLocation(Device device, String ipAddress, boolean expiry) {
        // 设置自动定位和状态
        if (StringUtils.isNotBlank(ipAddress)) {
            if (device.getActiveTime() == null) {
                device.setActiveTime(DateUtils.getNowDate());
            }
            // 定位方式(1=ip自动定位，2=设备定位，3=自定义)
            if (Integer.valueOf(1).equals(device.getLocationWay())) {
                device.setNetworkIp(ipAddress);
                //setLocation(ipAddress, device);
            }
        }
        int result = deviceMapper.updateDeviceStatus(device);
        if (expiry) {
            if (result == 0) {
                return 0;
            }
            // 原传播允许多行。确认本机在内，再写一次本机离线事件。
            Device stored = deviceMapper.lockSipRegistration(device.getDeviceId());
            if (result < 0 || !sameSipTarget(device, stored) || !Integer.valueOf(4).equals(stored.getStatus())) {
                throw new IllegalStateException("SIP 离线传播结果不可确认");
            }
        }
        DeviceLog deviceLog = new DeviceLog();
        deviceLog.setDeviceId(device.getDeviceId());
        deviceLog.setDeviceName(device.getDeviceName());
        deviceLog.setSerialNumber(device.getSerialNumber());
        deviceLog.setIsMonitor(0);
        deviceLog.setTenantId(device.getTenantId());
        deviceLog.setUserId(device.getTenantId());
        deviceLog.setUserName(device.getTenantName());
        deviceLog.setTenantName(device.getTenantName());
        deviceLog.setCreateTime(DateUtils.getNowDate());
        deviceLog.setCreateBy(device.getCreateBy());
        deviceLog.setMode(3);
        if (device.getStatus() == 3) {
            deviceLog.setLogValue("1");
            deviceLog.setRemark("设备上线");
            deviceLog.setIdentify("online");
            deviceLog.setLogType(5);
            log.info("设备上线,sn：{}", device.getSerialNumber());
        } else if (device.getStatus() == 4) {
            deviceLog.setLogValue("0");
            deviceLog.setRemark("设备离线");
            deviceLog.setIdentify("offline");
            deviceLog.setLogType(6);
            if (!expiry) {
                log.info("设备离线,sn：{}", device.getSerialNumber());
            }
        } else if (device.getStatus() == 2) {
            deviceLog.setLogValue("2");
            deviceLog.setRemark("设备禁用");
            deviceLog.setIdentify("disable");
            deviceLog.setLogType(8);
            log.info("设备禁用,sn：{}", device.getSerialNumber());
        }
        int logged = logService.saveDeviceLog(deviceLog);
        if (expiry && logged != 1) {
            throw new IllegalStateException("SIP 离线日志结果不可确认");
        }
        return result;
    }

    /**
     * @param device 设备状态
     * @return 结果
     */
    @Override
    public int updateDeviceStatus(Device device) {
        return deviceMapper.updateDeviceStatus(device);
    }

    /**
     * 更新固件版本
     *
     * @param device
     * @return
     */
    @Override
    public int updateDeviceFirmwareVersion(Device device) {
        return deviceMapper.updateDeviceFirmwareVersion(device);
    }

    /**
     * 上报设备信息
     *
     * @param device 设备
     * @return 结果
     */
    @Override
    @DSTransactional
    public int reportDevice(Device device, Device deviceEntity) {
        // 未采用设备定位则清空定位，定位方式(1=ip自动定位，2=设备定位，3=自定义)
        if (deviceEntity.getLocationWay() != 2) {
            device.setLatitude(null);
            device.setLongitude(null);
        }
        int result = 0;
        if (deviceEntity != null && device.getUserId() != null) {
            // 通过配网或者扫码关联设备后，设备的用户信息需要变更
            if (deviceEntity.getUserId().longValue() != device.getUserId().longValue()) {
                // 先删除设备的所有用户
                deviceUserMapper.deleteDeviceUserByDeviceId(new UserIdDeviceIdModel(null, deviceEntity.getDeviceId()));
                // 添加新的设备用户
                SysUser sysUser = userService.selectUserById(device.getUserId());
                DeviceUser deviceUser = new DeviceUser();
                deviceUser.setUserId(sysUser.getUserId());
                deviceUser.setUserName(sysUser.getUserName());
                deviceUser.setPhonenumber(sysUser.getPhonenumber());
                deviceUser.setDeviceId(deviceEntity.getDeviceId());
                deviceUser.setDeviceName(deviceEntity.getDeviceName());
                deviceUser.setTenantId(deviceEntity.getTenantId());
                deviceUser.setTenantName(deviceEntity.getTenantName());
                deviceUser.setIsOwner(1);
                deviceUser.setCreateTime(DateUtils.getNowDate());
                deviceUserMapper.insertDeviceUser(deviceUser);
                // 更新设备用户信息
                device.setUserId(device.getUserId());
                device.setUserName(sysUser.getUserName());
            }
            device.setUpdateTime(DateUtils.getNowDate());
            if (deviceEntity.getActiveTime() == null || deviceEntity.getActiveTime().equals("")) {
                device.setActiveTime(DateUtils.getNowDate());
            }
            // 不更新物模型
            device.setThingsModelValue(null);
            result = deviceMapper.updateDeviceBySerialNumber(device);
        }
        return result;
    }

    /**
     * 重置设备状态
     *
     * @return 结果
     */
    @Override
    public int resetDeviceStatus(String deviceNum) {
        int result = deviceMapper.resetDeviceStatus(deviceNum);
        return result;
    }

    /**
     * 删除设备
     *
     * @param deviceId 需要删除的设备主键
     * @return 结果
     */
    @Override
    @DSTransactional
    public int deleteDeviceByDeviceId(Long deviceId) throws SchedulerException {
        SysUser user = getLoginUser().getUser();
        // 是否为普通用户，普通用户如果不是设备所有者，只能删除设备用户和用户自己的设备关联分组信息
        boolean isGeneralUser = false;
        List<SysRole> roles = user.getRoles();
        for (int i = 0; i < roles.size(); i++) {
            if (roles.get(i).getRoleKey().equals("general")) {
                isGeneralUser = true;
                break;
            }
        }
        Device device = deviceMapper.selectDeviceByDeviceId(deviceId);
        if (isGeneralUser && device.getUserId().longValue() != user.getUserId()) {
            // 删除用户分组中的设备 普通用户，且不是设备所有者。
            deviceMapper.deleteDeviceGroupByDeviceId(new UserIdDeviceIdModel(user.getUserId(), deviceId));
            // 删除用户的设备用户信息。
            deviceUserMapper.deleteDeviceUserByDeviceId(new UserIdDeviceIdModel(user.getUserId(), deviceId));
        } else {
            // 删除设备分组。  租户、管理员和设备所有者
            deviceMapper.deleteDeviceGroupByDeviceId(new UserIdDeviceIdModel(null, deviceId));
            // 删除设备用户。
            deviceUserMapper.deleteDeviceUserByDeviceId(new UserIdDeviceIdModel(null, deviceId));
            // 删除定时任务 TODO - emq兼容
            // deviceJobService.deleteJobByDeviceIds(new Long[]{deviceId});
            // 批量删除设备监测日志
            logService.deleteDeviceLogByDeviceNumber(device.getSerialNumber());
            // 批量删除设备事件日志  DeviceNumber
            eventLogService.deleteEventLogByDeviceNumber(device.getSerialNumber());
            // 批量删除设备功能日志
            functionLogService.deleteFunctionLogByDeviceNumber(device.getSerialNumber());
            // redis中删除设备物模型（状态）
            String key = RedisKeyBuilder.buildTSLVCacheKey(device.getProductId(), device.getSerialNumber());
            redisCache.deleteObject(key);
            // 规则引擎按编号缓存产品归属，删除后不能让复用编号的设备命中旧产品。
            redisCache.deleteObject(RedisKeyBuilder.buildDeviceMsgCacheKey(device.getSerialNumber()));
            // 删除设备
            deviceMapper.deleteDeviceByDeviceIds(new Long[]{deviceId});
        }
        //查询是否有子设备
        Integer subDeviceCount = this.getSubDeviceCount(device.getSerialNumber());
        if (null != subDeviceCount && subDeviceCount > 0) {
            this.deleteSubDevice(device.getSerialNumber());
        }
        return 1;
    }

    /**
     * 根据网关编号删除子设备
     *
     * @param gwCode
     */
    @Override
    public void deleteSubDevice(String gwCode) {
        deviceMapper.deleteSubDevice(gwCode);
    }

    /**
     * 根据设备编号查询协议编码
     *
     * @param serialNumber
     * @return
     */
    @Override
    public Map<String, Object> selectProtocolBySerialNumber(String serialNumber) {
        return deviceMapper.selectProtocolBySerialNumber(serialNumber);
    }

    /**
     * 查询产品下所有设备，返回设备编号
     *
     * @param productId 产品id
     * @return
     */
    @Override
    public List<Device> selectDevicesByProductId(Long productId, Integer hasSub) {
        return deviceMapper.selectDevicesByProductId(productId, hasSub);
    }

    /**
     * 获取所有已经激活并不是禁用的设备
     *
     * @return
     */
    @Override
    public List<DeviceStatusVO> selectDeviceActive() {
        return deviceMapper.selectDeviceActive();
    }

    /**
     * 查询子设备总数
     *
     * @param gwDevCode 网关编号
     * @return 数量
     */
    @Override
    public Integer getSubDeviceCount(String gwDevCode) {
        return deviceMapper.getSubDeviceCount(gwDevCode);
    }


    /**
     * 批量更新设备状态
     *
     * @param serialNumbers 设备ids
     * @param status        状态
     */
    @Override
    public void batchChangeStatus(List<String> serialNumbers, DeviceStatus status) {
        if (CollectionUtils.isEmpty(serialNumbers)) {
            return;
        }
        //设备离线
        if (DeviceStatus.OFFLINE.equals(status)) {
            deviceMapper.batchChangeOffline(serialNumbers);
        } else if (DeviceStatus.ONLINE.equals(status)) {
            deviceMapper.batchChangeOnline(serialNumbers);
        }
        deviceCache.updateBatchDeviceStatusCache(serialNumbers, status);
    }

    /**
     * 查询在线的modbus网关设备
     *
     * @return
     */
    @Override
    public List<Device> selectOnlineModbusDevices() {
        return deviceMapper.selectOnlineModbusDevices();
    }

    /**
     * 根据设备编号查询设备信息 -不带缓存物模型值
     *
     * @param serialNumber
     * @return
     */
    @Override
    public Device selectDeviceNoModel(String serialNumber) {
        return deviceMapper.selectDeviceBySerialNumber(serialNumber);
    }

    /**
     * 获取设备MQTT连接参数
     * @param deviceId 设备id
     * @return
     */
    @Override
    public DeviceMqttConnectVO getMqttConnectData(Long deviceId) {
        DeviceMqttConnectVO connectVO = new DeviceMqttConnectVO();
        Long tenantId = IotCredentialAccess.managedTenantId(getLoginUser().getUser());
        DeviceMqttVO deviceMqttVO = deviceMapper.selectMqttConnectData(deviceId, tenantId);
        if (deviceMqttVO == null) {
            throw new ServiceException(MessageUtils.message("r09.device.connection.forbidden"), HttpStatus.FORBIDDEN);
        }
        // 不管认证方式，目前就只返回简单认证方式
        String password;
        if (ProductAuthConstant.AUTHORIZE.equals(deviceMqttVO.getIsAuthorize())) {
            // 查询产品授权码
            List<ProductAuthorize> productAuthorizeList = productAuthorizeService.listByProductId(deviceMqttVO.getProductId());
            if (CollectionUtils.isEmpty(productAuthorizeList)) {
                throw new ServiceException(MessageUtils.message("device.get.authorization.fail.please.config"));
            }
            List<ProductAuthorize> collect = productAuthorizeList.stream().filter(p -> p.getProductId().equals(deviceMqttVO.getDeviceId())).collect(Collectors.toList());
            ProductAuthorize productAuthorize = CollectionUtils.isEmpty(collect) ? productAuthorizeList.get(0) : collect.get(0);
            password = deviceMqttVO.getMqttPassword() + "&" + productAuthorize.getAuthorizeCode();
        } else {
            password = deviceMqttVO.getMqttPassword();
        }
        String clientId = ProductAuthConstant.CLIENT_ID_AUTH_TYPE_SIMPLE + "&" + deviceMqttVO.getSerialNumber() + "&" + deviceMqttVO.getProductId() + "&" + deviceMqttVO.getUserId();
        // 组装返回结果
        connectVO.setClientId(clientId).setUsername(deviceMqttVO.getMqttAccount()).setPasswd(password).setPort(brokerPort);
        connectVO.setSubscribeTopic("/" + deviceMqttVO.getProductId() + "/" + deviceMqttVO.getSerialNumber() + "/function/get");
        connectVO.setReportTopic("/" + deviceMqttVO.getProductId() + "/" + deviceMqttVO.getSerialNumber() + "/property/post");
        return connectVO;
    }

    /**
     * 根据IP获取地址
     *
     * @param ip
     * @return
     */
    private void setLocation(String ip, Device device) {
        String IP_URL = "http://whois.pconline.com.cn/ipJson.jsp";
        String address = "未知地址";
        // 内网不查询
        if (IpUtils.internalIp(ip)) {
            device.setNetworkAddress("内网IP");
        }
        try {
            String rspStr = HttpUtils.sendGet(IP_URL, "ip=" + ip + "&json=true", Constants.GBK);
            if (!StringUtils.isEmpty(rspStr)) {
                JSONObject obj = JSONObject.parseObject(rspStr);
                device.setNetworkAddress(obj.getString("addr"));
                System.out.println(device.getSerialNumber() + "- 设置地址：" + obj.getString("addr"));
                // 查询经纬度
                setLatitudeAndLongitude(obj.getString("city"), device);
            }
        } catch (Exception e) {
            log.error(e.getMessage());
        }
    }

    /**
     * 设置经纬度
     *
     * @param city
     */
    private void setLatitudeAndLongitude(String city, Device device) {
        String BAIDU_URL = "https://api.map.baidu.com/geocoder";
        String baiduResponse = HttpUtils.sendGet(BAIDU_URL, "address=" + city + "&output=json", Constants.GBK);
        if (!StringUtils.isEmpty(baiduResponse)) {
            JSONObject baiduObject = JSONObject.parseObject(baiduResponse);
            JSONObject location = baiduObject.getJSONObject("result").getJSONObject("location");
            device.setLongitude(location.getBigDecimal("lng"));
            device.setLatitude(location.getBigDecimal("lat"));
            System.out.println(device.getSerialNumber() + "- 设置经度：" + location.getBigDecimal("lng") + "，设置纬度：" + location.getBigDecimal("lat"));
        }
    }

    /**
     * 缓存设备状态到redis
     *
     * @return
     */
    public List<ThingsModelValueItem> cacheDeviceStatus(Long productId, String serialNumber) {
        // 获取物模型,设置默认值
        String thingsModels = thingsModelService.getCacheThingsModelByProductId(productId);
        JSONObject thingsModelObject = JSONObject.parseObject(thingsModels);
        JSONArray properties = thingsModelObject.getJSONArray("properties");
        JSONArray functions = thingsModelObject.getJSONArray("functions");
        List<ThingsModelValueItem> valueList = new ArrayList<>();
        if (!CollectionUtils.isEmpty(properties)) {
            valueList.addAll(properties.toJavaList(ThingsModelValueItem.class));
        }
        if (!CollectionUtils.isEmpty(functions)) {
            valueList.addAll(functions.toJavaList(ThingsModelValueItem.class));
        }
        String key = RedisKeyBuilder.buildTSLVCacheKey(productId, serialNumber);
        Map<String, String> maps = new HashMap<>();
        for (ThingsModelValueItem item : valueList) {
            String id = item.getTempSlaveId() == null ? item.getId() : item.getId() + "#" + item.getTempSlaveId();
            List<ThingsModel> params = item.getDatatype().getParams();
            ValueItem valueItem = new ValueItem();
            valueItem.setValue("");
            valueItem.setId(id);
            valueItem.setName(item.getName());
            valueItem.setShadow("");
            if (null != item.getDatatype()) {
                String type = item.getDatatype().getType();
                DataEnum dataEnum = DataEnum.convert(type);
                switch (dataEnum) {
                    case INTEGER:
                    case DECIMAL:
                    case STRING:
                    case ENUM:
                        if (null != item.getTempSlaveId()) {
                            valueItem.setSlaveId(item.getTempSlaveId());
                            valueItem.setRegArr(item.getId());
                        }
                        maps.put(id, JSONObject.toJSONString(valueItem));
                        break;
                    case ARRAY:
                        // 数组元素赋值（英文逗号分割的字符串,包含简单类型数组和对象类型数组，数组元素ID格式：array_01_humidity）
                        String defaultValue = " ";
                        if (item.getDatatype().getArrayType().equals("object")) {
                            for (int i = 0; i < item.getDatatype().getArrayCount(); i++) {
                                // 默认值需要保留为空格,便于解析字符串为数组
                                defaultValue = defaultValue + ", ";
                            }
                            for (ThingsModel param : params) {
                                valueItem.setValue(defaultValue);
                                valueItem.setShadow(defaultValue);
                                valueItem.setName(param.getName());
                                valueItem.setId(param.getId());
                                maps.put(param.getId(), JSONObject.toJSONString(valueItem));
                            }
                        } else {
                            for (int i = 0; i < item.getDatatype().getArrayCount(); i++) {
                                defaultValue = defaultValue + ", ";
                            }
                            valueItem.setValue(defaultValue);
                            valueItem.setShadow(defaultValue);
                            valueItem.setName(item.getName());
                            valueItem.setId(item.getId());
                            maps.put(item.getId(), JSONObject.toJSONString(valueItem));
                        }
                        break;
                    case OBJECT:
                        for (ThingsModel param : params) {
                            valueItem.setName(param.getName());
                            valueItem.setId(param.getId());
                            maps.put(param.getId(), JSONObject.toJSONString(valueItem));
                        }
                        break;
                }
            }
        }
        redisCache.hashPutAll(key, maps);
        return valueList;
    }


    private List<ThingsModelValueItem> getCacheDeviceStatus(Long productId, String deviceNumber) {
        String key = RedisKeyBuilder.buildTSLVCacheKey(productId, deviceNumber);
        Map<String, String> map = redisCache.hashEntity(key);
        List<ThingsModelValueItem> valueList = new ArrayList<>();
        if (map == null || map.size() == 0) {
            // 缓存设备状态（物模型值）到redis
            valueList = cacheDeviceStatus(productId, deviceNumber);
        } else {
            // 获取redis缓存的物模型值
            valueList = map.values().stream().map(s -> JSONObject.parseObject(s, ThingsModelValueItem.class))
                    .collect(Collectors.toList());
        }
        return valueList;
    }

    /**
     * 根据产品ID获取产品下所有编号
     * @param productId
     * @return
     */
    public String[] getDeviceNumsByProductId(Long productId){
        return deviceMapper.getDeviceNumsByProductId(productId);
    }

    @Override
    public List<ThingsModel> listThingsModel(Long deviceId) {
        Device device = deviceMapper.selectDeviceByDeviceId(deviceId);
        JSONObject thingsModelObject = JSONObject.parseObject(thingsModelService.getCacheThingsModelByProductId(device.getProductId()));
        JSONArray properties = thingsModelObject.getJSONArray("properties");
        JSONArray functions = thingsModelObject.getJSONArray("functions");
        List<ThingsModelValueItem> thingsModelValueItems = getCacheDeviceStatus(device.getProductId(), device.getSerialNumber());
        // 物模型转换赋值
        List<ThingsModel> thingsList = new ArrayList<>();
        if (!CollectionUtils.isEmpty(properties)) {
            thingsList.addAll(convertJsonToThingsList(properties, thingsModelValueItems, 1));
        }
        if (!CollectionUtils.isEmpty(functions)) {
            thingsList.addAll(convertJsonToThingsList(functions, thingsModelValueItems, 2));
        }
        return thingsList;
    }

}
