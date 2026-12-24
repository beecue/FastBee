package com.fastbee.security;

import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.core.redis.RedisKeyBuilder;
import com.fastbee.common.core.thingsModel.ThingsModelSimpleItem;
import com.fastbee.common.core.thingsModel.ThingsModelValuesInput;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.DeviceLog;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.DeviceUserMapper;
import com.fastbee.iot.model.ThingsModels.PropertyDto;
import com.fastbee.iot.service.IEventLogService;
import com.fastbee.iot.service.IFunctionLogService;
import com.fastbee.iot.service.impl.DeviceServiceImpl;
import com.fastbee.iot.service.impl.ThingsModelServiceImpl;
import com.fastbee.iot.tsdb.service.ILogService;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** 历史属性必须能通过设备 ID 限定的查询回读。 */
public class MqttPropertyHistoryTest {
    @Test
    public void deletingDeviceClearsItsPropertyValuesAndCachedRuleIdentity() throws Exception {
        DeviceServiceImpl service = new DeviceServiceImpl();
        RedisCache cache = mock(RedisCache.class);
        DeviceMapper devices = mock(DeviceMapper.class);
        ReflectionTestUtils.setField(service, "deviceMapper", devices);
        ReflectionTestUtils.setField(service, "deviceUserMapper", mock(DeviceUserMapper.class));
        ReflectionTestUtils.setField(service, "redisCache", cache);
        ReflectionTestUtils.setField(service, "logService", mock(ILogService.class));
        ReflectionTestUtils.setField(service, "eventLogService", mock(IEventLogService.class));
        ReflectionTestUtils.setField(service, "functionLogService", mock(IFunctionLogService.class));
        Device stored = new Device();
        stored.setDeviceId(75L);
        stored.setProductId(41L);
        stored.setSerialNumber("SENSOR01");
        when(devices.selectDeviceByDeviceId(75L)).thenReturn(stored);
        SysUser user = new SysUser();
        user.setUserId(1L);
        user.setRoles(List.of());
        LoginUser login = new LoginUser();
        login.setUser(user);
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getLoginUser).thenReturn(login);
            assertEquals(1, service.deleteDeviceByDeviceId(75L));
        }
        verify(devices).deleteDeviceByDeviceIds(new Long[]{75L});
        verify(cache).deleteObject(RedisKeyBuilder.buildTSLVCacheKey(41L, "SENSOR01"));
        verify(cache).deleteObject(RedisKeyBuilder.buildDeviceMsgCacheKey("SENSOR01"));
        verifyNoMoreInteractions(cache);
    }

    @Test
    public void historyUsesStoredDeviceIdentityAndExcludesShadowAndNonHistory() {
        DeviceServiceImpl service = spy(new DeviceServiceImpl());
        ThingsModelServiceImpl models = mock(ThingsModelServiceImpl.class);
        ILogService logs = mock(ILogService.class);
        ReflectionTestUtils.setField(service, "thingsModelService", models);
        ReflectionTestUtils.setField(service, "logService", logs);
        ReflectionTestUtils.setField(service, "redisCache", mock(RedisCache.class));
        Device stored = new Device();
        stored.setDeviceId(75L);
        stored.setDeviceName("模拟温度计");
        stored.setProductId(41L);
        stored.setSerialNumber("SENSOR01");
        doReturn(stored).when(service).selectDeviceBySerialNumber("SENSOR01");
        PropertyDto model = new PropertyDto();
        model.setType(1);
        model.setIsHistory(1);
        model.setIsMonitor(1);
        model.setName("温度");
        when(models.getSingleThingModels(41L, "temp")).thenReturn(model);
        ThingsModelValuesInput input = new ThingsModelValuesInput();
        input.setProductId(41L);
        input.setDeviceNumber("SENSOR01");
        input.setThingsModelValueRemarkItem(List.of(new ThingsModelSimpleItem("temp", "23", "")));

        service.reportDeviceThingsModelValue(input, 1, true);
        verifyNoInteractions(logs);
        service.reportDeviceThingsModelValue(input, 1, false);
        ArgumentCaptor<DeviceLog> row = ArgumentCaptor.forClass(DeviceLog.class);
        verify(logs).saveDeviceLog(row.capture());
        assertEquals(stored.getDeviceId(), row.getValue().getDeviceId());
        assertEquals(stored.getDeviceName(), row.getValue().getDeviceName());
        assertEquals(stored.getSerialNumber(), row.getValue().getSerialNumber());
        assertEquals("temp", row.getValue().getIdentify());
        assertEquals("23", row.getValue().getLogValue());
        model.setIsHistory(0);
        service.reportDeviceThingsModelValue(input, 1, false);
        verifyNoMoreInteractions(logs);
    }
}
