package com.fastbee.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.data.controller.DeviceLogController;
import com.fastbee.data.controller.FunctionLogController;
import com.fastbee.iot.domain.DeviceLog;
import com.fastbee.iot.domain.FunctionLog;
import com.fastbee.iot.mapper.DeviceLogMapper;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.IotDbLogMapper;
import com.fastbee.iot.model.LogDeviceScope;
import com.fastbee.iot.service.IDeviceLogService;
import com.fastbee.iot.service.IFunctionLogService;
import com.fastbee.iot.tsdb.service.impl.IotDbLogService;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.reflection.ParamNameResolver;
import org.apache.ibatis.scripting.defaults.DefaultParameterHandler;
import org.apache.ibatis.session.Configuration;
import org.junit.After;
import org.junit.Test;
import org.springframework.beans.BeanUtils;

import java.lang.reflect.Field;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** 验证列表的服务端范围与时序分页，不启动应用或连接外部存储。 */
public class R19LogListTest {
    @After public void clearPage() {
        PageHelper.clearPage();
    }

    @Test public void emptyScopeSkipsBothLogQueriesAndIgnoresSuppliedIdentity() throws Exception {
        DeviceMapper devices = mock(DeviceMapper.class);
        IotDataAccessGuard guard = new IotDataAccessGuard();
        inject(guard, "deviceMapper", devices);
        when(devices.selectVisibleLogDeviceIds(eq(11L), isNull())).thenAnswer(call -> {
            assertNull(PageHelper.getLocalPage());
            return List.of();
        });

        var reports = new DeviceLogController();
        var functions = new FunctionLogController();
        var reportService = mock(IDeviceLogService.class);
        var functionService = mock(IFunctionLogService.class);
        inject(reports, "dataAccessGuard", guard);
        inject(functions, "dataAccessGuard", guard);
        inject(reports, "deviceLogService", reportService);
        inject(functions, "functionLogService", functionService);
        DeviceLog report = new DeviceLog();
        report.setTenantId(22L);
        report.setSerialNumber("other");
        FunctionLog function = new FunctionLog();
        function.setUserId(22L);
        function.setSerialNumber("other");
        try (var security = mockStatic(SecurityUtils.class); var messages = mockStatic(MessageUtils.class)) {
            security.when(SecurityUtils::getLoginUser).thenReturn(new LoginUser(11L, 7L, new SysUser(11L), Set.of()));
            for (var result : List.of(reports.list(report), functions.list(function))) {
                assertTrue(result.getRows().isEmpty());
                assertEquals(0, result.getTotal());
            }
        }
        verify(devices).selectVisibleLogDeviceIds(11L, null);
        verifyNoMoreInteractions(devices);
        verifyNoInteractions(reportService, functionService);
        assertNull(PageHelper.getLocalPage());
    }

    @Test public void scopeIsNotARequestOrResponseProperty() throws Exception {
        var mapper = new ObjectMapper();
        var report = new DeviceLog();
        var function = new FunctionLog();
        var scope = new LogDeviceScope(List.of(7L));
        report.restrictToDevices(scope);
        function.setDeviceId(7L);
        assertNull(BeanUtils.getPropertyDescriptor(FunctionLog.class, "logScope"));
        assertFalse(mapper.valueToTree(function).has("deviceId"));
        assertNull(BeanUtils.getPropertyDescriptor(DeviceLog.class, "logScope").getWriteMethod());
        for (Object log : List.of(report, function)) {
            assertNull(BeanUtils.getPropertyDescriptor(log.getClass(), "visibleSerialNumbers"));
            assertFalse(mapper.valueToTree(log).has("logScope"));
            assertFalse(mapper.valueToTree(log).has("visibleSerialNumbers"));
        }
    }

    @Test public void monitorBindsOneLimitWithoutTopLevelPageArguments() throws Exception {
        Configuration cfg = new Configuration();
        cfg.getTypeAliasRegistry().registerAlias(DeviceLog.class);
        String resource = "mapper/iot/DeviceLogMapper.xml";
        try (var xml = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, cfg, resource, cfg.getSqlFragments()).parse();
        }
        var query = new DeviceLog();
        query.setPageNum(2);
        query.setPageSize(20);
        query.setTotal(5);
        query.setIdentify("temp");
        query.restrictToDevices(new LogDeviceScope(List.of(301L)));
        var method = DeviceLogMapper.class.getMethod("selectMonitorList", DeviceLog.class);
        Object params = new ParamNameResolver(cfg, method).getNamedParams(new Object[]{query});
        assertTrue(params instanceof java.util.Map<?, ?>);
        var named = (java.util.Map<?, ?>) params;
        assertFalse(named.containsKey("pageNum"));
        assertFalse(named.containsKey("pageSize"));
        var mapped = cfg.getMappedStatement(DeviceLogMapper.class.getName() + "." + method.getName());
        var bound = mapped.getBoundSql(params);
        String sql = bound.getSql().replaceAll("\\s+", " ").trim();
        assertTrue(sql.contains("device_id in"));
        assertTrue(sql.endsWith("order by create_time desc, log_id desc limit ?"));
        var jdbc = mock(PreparedStatement.class);
        new DefaultParameterHandler(mapped, params, bound).setParameters(jdbc);
        verify(jdbc).setLong(1, 301L);
        verify(jdbc).setString(2, "temp");
        verify(jdbc).setInt(3, 5);
    }

    @Test public void iotDbParametersBindScopeIdentifierAndOffset() throws Exception {
        Configuration cfg = new Configuration();
        String resource = "mapper/iot/IotDbLogMapper.xml";
        try (var xml = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, cfg, resource, cfg.getSqlFragments()).parse();
        }
        DeviceLog query = new DeviceLog();
        query.restrictToDevices(new LogDeviceScope(List.of(1L, 2L)));
        query.setIdentify("temp");
        query.setIsMonitor(0);
        var method = IotDbLogMapper.class.getMethod("selectDeviceLogList", DeviceLog.class, int.class, long.class);
        var params = new ParamNameResolver(cfg, method).getNamedParams(new Object[]{query, 20, 20L});
        var statement = cfg.getMappedStatement(IotDbLogMapper.class.getName() + "." + method.getName());
        var sql = statement.getBoundSql(params);
        PreparedStatement jdbc = mock(PreparedStatement.class);
        new DefaultParameterHandler(statement, params, sql).setParameters(jdbc);
        verify(jdbc).setLong(1, 1L);
        verify(jdbc).setLong(2, 2L);
        verify(jdbc).setInt(3, 0);
        verify(jdbc).setString(4, "'%temp%'");
        verify(jdbc).setInt(5, 20);
        verify(jdbc).setLong(6, 20L);
        assertFalse(sql.getSql().contains("serial_number in"));
        assertFalse(sql.getSql().contains("device_id is null"));
        assertTrue(sql.getSql().substring(0, sql.getSql().indexOf("FROM")).contains("serial_number"));
    }

    @Test public void iotDbOwnsPaginationAndReleasesItEvenOnError() throws Exception {
        var service = new IotDbLogService();
        var mapper = mock(IotDbLogMapper.class);
        inject(service, "iotDbLogMapper", mapper);
        DeviceLog query = new DeviceLog();
        when(mapper.countDeviceLogs(query)).thenAnswer(call -> {
            assertNull(PageHelper.getLocalPage());
            return 21L;
        }).thenReturn(null).thenThrow(new IllegalStateException("计数异常"));
        when(mapper.selectDeviceLogList(query, 20, 20L)).thenReturn(List.of(new DeviceLog()));
        PageHelper.startPage(2, 20);
        var rows = service.selectDeviceLogList(query);
        assertEquals(21, new PageInfo<>(rows).getTotal());
        assertEquals(1, rows.size());
        PageHelper.startPage(1, 20);
        assertTrue(service.selectDeviceLogList(query).isEmpty());
        PageHelper.startPage(1, 20);
        assertThrows(IllegalStateException.class, () -> service.selectDeviceLogList(query));
        verify(mapper).selectDeviceLogList(any(), anyInt(), anyLong());
        assertNull(PageHelper.getLocalPage());
    }

    private static void inject(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
