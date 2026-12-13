package com.fastbee.security;

import com.fastbee.iot.domain.DeviceLog;
import com.fastbee.iot.mapper.IotDbLogMapper;
import com.fastbee.iot.model.LogDeviceScope;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.reflection.ParamNameResolver;
import org.apache.ibatis.scripting.defaults.DefaultParameterHandler;
import org.apache.ibatis.session.Configuration;
import org.apache.iotdb.jdbc.IoTDBConnection;
import org.apache.iotdb.jdbc.IoTDBPreparedStatement;
import org.apache.iotdb.service.rpc.thrift.IClientRPCService;
import org.apache.iotdb.service.rpc.thrift.TSExecuteStatementReq;
import org.junit.Before;
import org.junit.Test;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** 只运行本地 JDBC 驱动生成查询的逻辑，在 RPC 替身处截获文本，不建立连接。 */
public class R20IotDbTextTest {
    private final Configuration configuration = new Configuration();
    private final IoTDBConnection connection = mock(IoTDBConnection.class);
    private final AtomicReference<String> sent = new AtomicReference<>();

    private static class Captured extends RuntimeException {
    }

    @Before public void prepare() throws Exception {
        String resource = "mapper/iot/IotDbLogMapper.xml";
        try (var xml = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, configuration, resource, configuration.getSqlFragments()).parse();
        }
        IClientRPCService.Iface rpc = mock(IClientRPCService.Iface.class);
        when(connection.getClient()).thenReturn(rpc);
        doCallRealMethod().when(connection).prepareStatement(anyString());
        when(rpc.requestStatementId(anyLong())).thenReturn(12L);
        when(rpc.closeOperation(any())).thenReturn(new org.apache.iotdb.common.rpc.thrift.TSStatus(200));
        when(rpc.executeStatementV2(any())).thenAnswer(call -> {
            sent.set(call.<TSExecuteStatementReq>getArgument(0).getStatement());
            throw new Captured();
        });
        System.out.println("JDBC " + IoTDBPreparedStatement.class.getProtectionDomain().getCodeSource().getLocation());
    }

    private String capture(DeviceLog query, boolean count, long offset) throws Exception {
        var method = count ? IotDbLogMapper.class.getMethod("countDeviceLogs", DeviceLog.class)
                : IotDbLogMapper.class.getMethod("selectDeviceLogList", DeviceLog.class, int.class, long.class);
        Object[] args = count ? new Object[]{query} : new Object[]{query, 20, offset};
        return capture(method, args);
    }

    private String capture(java.lang.reflect.Method method, Object... args) throws Exception {
        Object params = new ParamNameResolver(configuration, method).getNamedParams(args);
        var mapped = configuration.getMappedStatement(IotDbLogMapper.class.getName() + "." + method.getName());
        var bound = mapped.getBoundSql(params);
        sent.set(null);
        try (PreparedStatement statement = connection.prepareStatement(bound.getSql())) {
            assertTrue(statement instanceof IoTDBPreparedStatement);
            new DefaultParameterHandler(mapped, params, bound).setParameters(statement);
            assertThrows(Captured.class, statement::execute);
        }
        String text = sent.get();
        assertNotNull(text);
        System.out.println("RPC " + text.replaceAll("\\s+", " ").trim());
        return text;
    }

    @Test public void restrictedCountAndRows() throws Exception {
        DeviceLog query = new DeviceLog();
        query.restrictToDevices(new LogDeviceScope(List.of(1L, 2L)));
        query.setIsMonitor(0);
        query.setSerialNumber("AB12");
        query.setIdentify("temp_01");
        String count = capture(query, true, 0);
        String first = capture(query, false, 0);
        String second = capture(query, false, 20);
        for (String sql : List.of(count, first, second)) {
            assertTrue(sql.contains("'AB12'"));
            assertTrue(sql.replaceAll("\\s+", "").contains("device_idin(1,2)"));
            assertFalse(sql.contains("device_id is null"));
            assertTrue(sql.contains("serial_number = 'AB12'"));
            assertTrue(sql.contains("identify LIKE '%temp_01%'"));
            assertFalse(sql.contains("?"));
            assertEquals(count.substring(count.indexOf("WHERE")).trim(),
                    sql.substring(sql.indexOf("WHERE")).split("ORDER BY")[0].trim());
        }
        assertTrue(count.contains("count(log_type) AS total"));
        assertFalse(count.contains("LIMIT"));
        assertTrue(first.trim().endsWith("LIMIT 20 OFFSET 0"));
        assertTrue(second.trim().endsWith("LIMIT 20 OFFSET 20"));
    }

    @Test public void quotedAndMultilingualValues() throws Exception {
        DeviceLog query = new DeviceLog();
        query.restrictToDevices(new LogDeviceScope(List.of(1L, 2L)));
        query.setSerialNumber("楼层'甲?A");
        query.setIdentify("温度'1_%?");
        String count = capture(query, true, 0);
        String rows = capture(query, false, 0);
        for (String sql : List.of(count, rows)) {
            assertTrue(sql.contains("serial_number = '楼层''甲?A'"));
            assertTrue(sql.contains("identify LIKE '%温度''1_%?%'"));
            assertTrue(sql.replaceAll("\\s+", "").contains("device_idin(1,2)"));
            assertFalse(sql.contains("serial_number in"));
        }
    }

    @Test public void optionalTextFiltersBindIndependently() throws Exception {
        DeviceLog byScope = new DeviceLog();
        byScope.restrictToDevices(new LogDeviceScope(List.of(11L, 22L)));
        DeviceLog byNumber = new DeviceLog();
        byNumber.setSerialNumber("0012");
        DeviceLog byPattern = new DeviceLog();
        byPattern.setIdentify("温度_1");
        for (boolean count : List.of(true, false)) {
            String restricted = capture(byScope, count, 0).replaceAll("\\s+", " ");
            assertTrue(restricted.replace(" ", "").contains("device_idin(11,22)"));
            assertFalse(restricted.contains("tenant_id ="));
            assertFalse(restricted.contains("serial_number in"));
            assertFalse(restricted.contains("serial_number ="));
            String numbered = capture(byNumber, count, 0);
            assertTrue(numbered.contains("serial_number = '0012'"));
            assertFalse(numbered.contains("device_id in"));
            String pattern = capture(byPattern, count, 0);
            assertTrue(pattern.contains("identify LIKE '%温度_1%'"));
            assertFalse(pattern.contains("serial_number ="));
        }
    }

    @Test public void monitorAndHistoryUseStableIdAndBoundValues() throws Exception {
        DeviceLog query = new DeviceLog();
        query.restrictToDevices(new LogDeviceScope(List.of(301L)));
        query.setDeviceId(301L);
        query.setSerialNumber("旧'号?N1");
        query.setBeginTime("1720000000000");
        query.setEndTime("1720000001234");
        query.setIdentify("%温'度%");
        query.setIdentityList(List.of("a'1", "b?2"));
        query.setTotal(5);
        String monitor = capture(IotDbLogMapper.class.getMethod("selectMonitorList", DeviceLog.class), query);
        String history = capture(IotDbLogMapper.class.getMethod("listHistory", DeviceLog.class), query);
        assertTrue(monitor.contains("identify LIKE '%温''度%'"));
        assertTrue(monitor.trim().endsWith("LIMIT 5"));
        assertTrue(history.contains("'a''1'"));
        assertTrue(history.contains("'b?2'"));
        for (String sql : List.of(monitor, history, capture(query, true, 0), capture(query, false, 0))) {
            assertTrue(sql.replaceAll("\\s+", "").contains("device_idin(301)"));
            assertTrue(sql.contains("device_id = 301"));
            assertTrue(sql.contains("serial_number = '旧''号?N1'"));
            assertTrue(sql.contains("time >= 1720000000000"));
            assertTrue(sql.contains("time <= 1720000001234"));
            assertFalse(sql.contains("device_id is null"));
        }
    }

    @Test public void globalProjectionUsesExistingMeasurements() throws Exception {
        DeviceLog query = new DeviceLog();
        String count = capture(query, true, 0);
        String rows = capture(query, false, 0);
        for (String sql : List.of(count, rows)) {
            assertFalse(sql.contains("serial_number in"));
            assertFalse(sql.contains("identify LIKE"));
            assertFalse(sql.contains("model_name"));
        }
        assertTrue(rows.startsWith("SELECT log_type, log_value, device_id, device_name, serial_number, identify,"));
    }
}
