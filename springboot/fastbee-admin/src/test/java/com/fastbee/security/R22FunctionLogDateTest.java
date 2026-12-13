package com.fastbee.security;

import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.data.controller.FunctionLogController;
import com.fastbee.iot.domain.FunctionLog;
import com.fastbee.iot.mapper.FunctionLogMapper;
import com.fastbee.iot.service.IFunctionLogService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.pagehelper.PageHelper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.BeanUtils;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindException;

import java.sql.Timestamp;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 经过真实表单绑定及 MyBatis 动态条件，不启动应用或生成工作簿。 */
public class R22FunctionLogDateTest {
    private final IFunctionLogService service = mock(IFunctionLogService.class);
    private final Configuration configuration = new Configuration();
    private MockedStatic<MessageUtils> messages;
    private MockMvc mvc;

    @Before public void setup() throws Exception {
        configuration.getTypeAliasRegistry().registerAlias(FunctionLog.class);
        String resource = "mapper/iot/FunctionLogMapper.xml";
        try (var xml = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, configuration, resource, configuration.getSqlFragments()).parse();
        }
        var guard = mock(IotDataAccessGuard.class);
        when(guard.canReadUnassignedLogs(null)).thenReturn(true);
        var controller = new FunctionLogController();
        ReflectionTestUtils.setField(controller, "dataAccessGuard", guard);
        ReflectionTestUtils.setField(controller, "functionLogService", service);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
        messages = mockStatic(MessageUtils.class);
    }

    @After public void cleanup() {
        if (messages != null) messages.close();
        PageHelper.clearPage();
    }

    private String where(FunctionLog query) {
        String id = FunctionLogMapper.class.getName() + ".selectFunctionLogList";
        return configuration.getMappedStatement(id).getBoundSql(query).getSql().replaceAll("\\s+", " ");
    }

    private List<FunctionLog> fetchBoth(String end) throws Exception {
        var list = get("/iot/log/list").accept(MediaType.APPLICATION_JSON)
                .queryParam("beginTime", "2024-02-29").queryParam("endTime", end);
        var export = post("/iot/log/export").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .formField("beginTime", "2024-02-29").formField("endTime", end);
        assertEquals(200, mvc.perform(list).andReturn().getResponse().getStatus());
        assertNull(PageHelper.getLocalPage());
        try (var excel = mockConstruction(ExcelUtil.class)) {
            assertEquals(200, mvc.perform(export).andReturn().getResponse().getStatus());
            assertEquals(1, excel.constructed().size());
        }
        assertNull(PageHelper.getLocalPage());
        var bound = ArgumentCaptor.forClass(FunctionLog.class);
        verify(service, times(2)).selectFunctionLogList(bound.capture());
        return bound.getAllValues();
    }

    @Test public void dateOnlyIncludesLeapDayUntilNextMidnight() throws Exception {
        for (var query : fetchBoth("2024-02-29")) {
            assertEquals(Timestamp.valueOf("2024-02-29 00:00:00").getTime(), query.getBeginTime().getTime());
            assertEquals(Timestamp.valueOf("2024-03-01 00:00:00").getTime(), query.getEndTimeExclusive().getTime());
            assertTrue(where(query).contains("create_time >= ? and create_time < ?"));
            assertFalse(new ObjectMapper().valueToTree(query).has("endTimeExclusive"));
        }
        assertNull(BeanUtils.getPropertyDescriptor(FunctionLog.class, "endTimeExclusive").getWriteMethod());
    }

    @Test public void explicitMidnightRemainsAnInclusiveInstant() throws Exception {
        for (var query : fetchBoth("2024-02-29 00:00:00")) {
            assertNull(query.getEndTimeExclusive());
            assertEquals(Timestamp.valueOf("2024-02-29 00:00:00").getTime(), query.getEndTime().getTime());
            assertTrue(where(query).contains("create_time >= ? and create_time <= ?"));
        }
    }

    @Test public void invalidCalendarDateDoesNotDropTheFilter() throws Exception {
        var invalid = mvc.perform(get("/iot/log/list").queryParam("endTime", "2025-02-29")).andReturn();
        assertTrue(invalid.getResolvedException() instanceof BindException);
        verifyNoInteractions(service);
        assertNull(PageHelper.getLocalPage());
    }
}
