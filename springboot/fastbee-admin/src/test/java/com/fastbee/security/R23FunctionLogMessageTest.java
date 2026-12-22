package com.fastbee.security;

import cn.dev33.satoken.exception.NotPermissionException;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysRole;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.data.controller.FunctionLogController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.iot.domain.FunctionLog;
import com.fastbee.iot.mapper.FunctionLogMapper;
import com.fastbee.iot.service.IFunctionLogService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 用项目语言解析、权限拦截和异常处理核对表单错误的最终响应。 */
public class R23FunctionLogMessageTest {
    private final IFunctionLogService logs = mock(IFunctionLogService.class);
    private final ObjectMapper json = new ObjectMapper();
    private TestMessages messages;
    private MockMvc mvc;

    @Before public void setup() throws Exception {
        messages = new TestMessages();
        var controller = new FunctionLogController();
        ReflectionTestUtils.setField(controller, "functionLogService", logs);
        ReflectionTestUtils.setField(controller, "dataAccessGuard", new IotDataAccessGuard());
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setLocaleResolver(new I18nConfig().localeResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new SessionPermissionInterceptor()).build();
    }

    @After public void cleanup() throws Exception {
        TestSaToken.clear();
        LocaleContextHolder.resetLocaleContext();
        PageHelper.clearPage();
        messages.close();
    }

    private void login(boolean export) {
        login(export, true);
    }

    private void login(boolean export, boolean global) {
        TestSaToken.clear();
        String grant = export ? "iot:log:export" : "iot:log:list";
        SysUser user = new SysUser(44L);
        user.setDeptId(77L);
        SysRole role = new SysRole();
        role.setDataScope(global ? "1" : "5");
        role.setStatus("0");
        role.setPermissions(Set.of(grant));
        user.setRoles(List.of(role));
        TestSaToken.bind(new LoginUser(44L, 77L, user, Set.of(grant)));
    }

    private String response(boolean export, String language, String field, String input, int code) throws Exception {
        var request = export ? post("/iot/log/export").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .characterEncoding("UTF-8").formField(field, input) : get("/iot/log/list").queryParam(field, input);
        if (!language.isEmpty()) request.header(Constants.LANGUAGE, language);
        var result = mvc.perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
        var response = result.getResponse();
        var body = json.readTree(response.getContentAsByteArray());
        System.out.printf("MESSAGE %s lang=[%s] field=%s http=%d type=%s body=%s%n",
                export ? "POST" : "GET", language, field, response.getStatus(), response.getContentType(), body);
        assertEquals(200, response.getStatus());
        assertTrue(MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(response.getContentType())));
        assertEquals(code, body.path("code").asInt());
        assertEquals(2, body.size());
        assertNull(PageHelper.getLocalPage());
        String msg = body.get("msg").asText();
        if ("deviceId".equals(field)) {
            assertTrue(result.getResolvedException() instanceof BindException);
            assertEquals(((BindException) result.getResolvedException()).getFieldError().getDefaultMessage(), msg);
        }
        return msg;
    }

    @Test public void invalidDatesUseOnlyTheCurrentRequestLanguage() throws Exception {
        List<String> expected = new ArrayList<>();
        List<String> actual = new ArrayList<>();
        try (var excel = mockConstruction(ExcelUtil.class)) {
            for (boolean export : List.of(false, true)) {
                login(export);
                for (String lang : List.of("zh-CN", "en-US", "", "en-US", "fr-FR", "zh-CN")) {
                    for (String field : List.of("beginTime", "endTime")) {
                        String input = field.equals("beginTime") ? "2026-02-30" : "invalid-date";
                        actual.add(response(export, lang, field, input, 500));
                        expected.add("en-US".equals(lang) ? "Enter a valid date or time." : "请输入有效的日期或时间。");
                    }
                }
            }
            verifyNoInteractions(logs);
            assertTrue(excel.constructed().isEmpty());
            assertEquals(expected, actual);
        }
    }

    @Test public void otherFieldsAndMissingPermissionKeepTheirContracts() throws Exception {
        try (var excel = mockConstruction(ExcelUtil.class)) {
            for (boolean export : List.of(false, true)) {
                login(export);
                response(export, "en-US", "deviceId", "bad-id", 500);
                login(!export);
                response(export, "en-US", "endTime", "invalid-date", 403);
            }
            verifyNoInteractions(logs);
            assertTrue(excel.constructed().isEmpty());
        }
    }

    private static final String BAD_ID = "bad-id";
    private static final String OVERFLOW = "9223372036854775808";
    private static final String ID_ZH = "设备 ID 格式无效。";
    private static final String ID_EN = "Invalid device ID format.";

    private MockHttpServletRequestBuilder logRequest(boolean export, String lang, String... pairs) {
        var request = export ? post("/iot/log/export").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .characterEncoding("UTF-8") : get("/iot/log/list");
        if (!lang.isEmpty()) request.header(Constants.LANGUAGE, lang);
        for (int i = 0; i < pairs.length; i += 2) {
            if (export) request.formField(pairs[i], pairs[i + 1]);
            else request.queryParam(pairs[i], pairs[i + 1]);
        }
        return request;
    }

    /** 保留真实的绑定异常、字段顺序和响应。仅使用合成查询值。 */
    private List<FieldError> failure(boolean export, String lang, int code, String... pairs) throws Exception {
        return failure("R36", export, lang, code, pairs);
    }

    private List<FieldError> failure(String group, boolean export, String lang, int code, String... pairs) throws Exception {
        try (var excel = mockConstruction(ExcelUtil.class)) {
            var result = mvc.perform(logRequest(export, lang, pairs).accept(MediaType.APPLICATION_JSON)).andReturn();
            var response = result.getResponse();
            var body = json.readTree(response.getContentAsByteArray());
            var error = result.getResolvedException();
            assertNotNull(error);
            var fields = error instanceof BindException bind ? bind.getFieldErrors() : List.<FieldError>of();
            var sample = json.createObjectNode();
            sample.put("method", result.getRequest().getMethod()).put("path", result.getRequest().getRequestURI())
                    .put("lang", lang).put("http", response.getStatus()).put("type", response.getContentType())
                    .put("exception", error.getClass().getSimpleName()).put("queries", mockingDetails(logs).getInvocations().size())
                    .put("workbooks", excel.constructed().size()).put("pageClear", PageHelper.getLocalPage() == null);
            sample.set("input", json.valueToTree(pairs));
            sample.set("body", body);
            var errors = sample.putArray("errors");
            for (var field : fields) {
                errors.addObject().put("field", field.getField()).put("code", field.getCode())
                        .put("binding", field.isBindingFailure()).put("message", field.getDefaultMessage())
                        .put("rejected", field.getRejectedValue() != null);
            }
            System.out.println(group + "-HTTP " + sample);
            assertEquals(200, response.getStatus());
            assertTrue(MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(response.getContentType())));
            assertEquals(2, body.size());
            assertEquals(code, body.path("code").asInt());
            assertTrue(body.path("msg").isTextual());
            assertNull(PageHelper.getLocalPage());
            verifyNoInteractions(logs);
            assertTrue(excel.constructed().isEmpty());
            if (code == 403) {
                assertTrue(error instanceof NotPermissionException);
                assertTrue(fields.isEmpty());
                assertEquals("en-US".equals(lang) ? "Permission denied. Contact your administrator." : "没有权限，请联系管理员授权",
                        body.get("msg").asText());
            } else {
                assertTrue(error instanceof BindException);
                assertEquals(pairs.length / 2, fields.size());
                assertEquals(fields.get(0).getDefaultMessage(), body.get("msg").asText());
                for (var field : fields) {
                    assertTrue(field.isBindingFailure());
                    assertEquals("typeMismatch", field.getCode());
                }
            }
            return fields;
        }
    }

    @Test public void deviceIdFailuresFollowEachRequestAndNeverEchoInput() throws Exception {
        List<String> expected = new ArrayList<>();
        List<FieldError> errors = new ArrayList<>();
        for (boolean export : List.of(false, true)) {
            login(export);
            for (String lang : List.of("en-US", "zh-CN", "en", "zh", "en-US", "", "fr-FR", "en-US", "en-US-invalid-tag")) {
                for (String input : List.of(BAD_ID, OVERFLOW, "-9223372036854775809")) {
                    errors.addAll(failure(export, lang, 500, "deviceId", input));
                    expected.add(lang.equals("en") || lang.equals("en-US") ? ID_EN : ID_ZH);
                }
            }
        }
        // 在同一夹具中连续切语并收齐回执后再比较文案。
        assertEquals(expected, errors.stream().map(FieldError::getDefaultMessage).toList());
        for (var field : errors) {
            assertEquals("deviceId", field.getField());
            assertNull(field.getRejectedValue());
            String message = field.getDefaultMessage();
            for (String fragment : List.of(BAD_ID, "92233720368547758", "java.", "deviceId", "typeMismatch",
                    "convert", "iot.functionLog.")) {
                assertFalse(message.contains(fragment));
            }
        }
    }

    @Test public void mixedDatesKeepFirstErrorAndEachFieldsLanguage() throws Exception {
        List<String> expected = new ArrayList<>();
        List<String> actual = new ArrayList<>();
        for (boolean export : List.of(false, true)) {
            login(export);
            for (String lang : List.of("zh-CN", "en-US")) {
                boolean english = lang.equals("en-US");
                String date = english ? "Enter a valid date or time." : "请输入有效的日期或时间。";
                String id = english ? ID_EN : ID_ZH;
                var begin = failure(export, lang, 500, "deviceId", BAD_ID, "beginTime", "2026-02-30");
                var end = failure(export, lang, 500, "endTime", "bad-date", "deviceId", OVERFLOW);
                assertEquals(List.of("beginTime", "deviceId"), begin.stream().map(FieldError::getField).toList());
                assertEquals(List.of("deviceId", "endTime"), end.stream().map(FieldError::getField).toList());
                expected.addAll(List.of(date, id, id, date));
                begin.forEach(field -> actual.add(field.getDefaultMessage()));
                end.forEach(field -> actual.add(field.getDefaultMessage()));
            }
        }
        assertEquals(expected, actual);
    }

    @Test public void missingPermissionComesBeforeBindingAndLogTypeUsesItsOwnMessage() throws Exception {
        List<FieldError> types = new ArrayList<>();
        for (boolean export : List.of(false, true)) {
            login(!export);
            for (String lang : List.of("zh-CN", "en-US")) {
                failure(export, lang, 403, "deviceId", BAD_ID);
                failure(export, lang, 403, "deviceId", OVERFLOW, "endTime", "bad-date");
            }
            login(export);
            var type = failure(export, "en-US", 500, "funType", "wrong-kind").get(0);
            assertEquals("funType", type.getField());
            assertNotEquals(ID_EN, type.getDefaultMessage());
            types.add(type);
        }
        for (var type : types) {
            assertEquals("Invalid log type format.", type.getDefaultMessage());
            assertNull(type.getRejectedValue());
            assertFalse(type.getDefaultMessage().contains("wrong-kind"));
        }
    }

    @Test public void unassignedLogsStayLimitedToGlobalUnfilteredReads() throws Exception {
        for (boolean global : List.of(true, false)) {
            for (boolean export : List.of(false, true)) {
                login(export, global);
                failure(export, "en-US", 500, "deviceId", BAD_ID);
                checkScope(export, global, null);
                for (String id : List.of("", " ", "17", "0", "-1", Long.toString(Long.MAX_VALUE))) {
                    checkScope(export, global, id);
                }
            }
        }
    }

    private void checkScope(boolean export, boolean global, String input) throws Exception {
        boolean allowed = global && (input == null || input.isBlank());
        var request = logRequest(export, "en-US", "pageNum", "2", "pageSize", "2");
        if (input != null) {
            if (export) request.formField("deviceId", input);
            else request.queryParam("deviceId", input);
        }
        // 服务只提供受控数据，判属、分页启动与清理由真实控制器处理。
        var rows = new ArrayList<FunctionLog>();
        for (long i = 1; i <= 5; i++) {
            var row = new FunctionLog();
            row.setId(i);
            rows.add(row);
        }
        when(logs.selectFunctionLogList(any())).thenAnswer(call -> {
            assertNull(((FunctionLog) call.getArgument(0)).getDeviceId());
            if (export) {
                assertNull(PageHelper.getLocalPage());
                return rows;
            }
            Page<FunctionLog> page = PageHelper.getLocalPage();
            assertEquals(2, page.getPageNum());
            assertEquals(2, page.getPageSize());
            page.setTotal(rows.size());
            page.addAll(rows.subList(2, 4));
            return page;
        });
        try (var excel = mockConstruction(ExcelUtil.class)) {
            var result = mvc.perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
            var response = result.getResponse();
            assertEquals(200, response.getStatus());
            assertNull(result.getResolvedException());
            assertNull(PageHelper.getLocalPage());
            verify(logs, times(allowed ? 1 : 0)).selectFunctionLogList(any());
            assertEquals(export ? 1 : 0, excel.constructed().size());
            var sample = json.createObjectNode();
            if (export) {
                var calls = mockingDetails(excel.constructed().get(0)).getInvocations();
                assertEquals(1, calls.size());
                var call = calls.iterator().next();
                assertEquals("exportExcel", call.getMethod().getName());
                List<?> exported = call.getArgument(1);
                assertEquals(allowed ? rows : List.of(), exported);
                assertEquals("设备服务下发日志数据", call.getArgument(2));
                sample.put("exported", exported.size());
            } else {
                var body = json.readTree(response.getContentAsByteArray());
                sample.set("body", body);
                assertEquals(200, body.path("code").asInt());
                assertEquals(allowed ? 5 : 0, body.get("total").asInt());
                assertEquals(allowed ? 2 : 0, body.get("rows").size());
                if (allowed) {
                    assertEquals(3L, body.at("/rows/0/id").asLong());
                    assertEquals(4L, body.at("/rows/1/id").asLong());
                }
            }
            sample.put("method", result.getRequest().getMethod()).put("global", global).put("input", input)
                    .put("queries", mockingDetails(logs).getInvocations().size()).put("workbooks", excel.constructed().size())
                    .put("pageClear", PageHelper.getLocalPage() == null);
            System.out.println("R36-SCOPE " + sample);
        }
        reset(logs);
    }

    private record NumericFilter(String field, String zh, String en) {
        boolean wide() { return field.equals("userId"); }
        String message(String lang) { return lang.equals("en") || lang.equals("en-US") ? en : zh; }
    }

    private static final List<NumericFilter> FILTERS = List.of(
            new NumericFilter("funType", "日志类型格式无效。", "Invalid log type format."),
            new NumericFilter("mode", "模式格式无效。", "Invalid mode format."),
            new NumericFilter("userId", "用户 ID 格式无效。", "Invalid user ID format."),
            new NumericFilter("resultCode", "结果码格式无效。", "Invalid result code format."));

    @Test public void numericFiltersUseTheCurrentLanguageWithoutEchoingValues() throws Exception {
        // 先收齐同一批输入的回执，单项文案不匹配时仍能核对两个接口和全部语言。
        record Check(FieldError field, String input, String expected) {}
        List<Check> checks = new ArrayList<>();
        for (var filter : FILTERS) {
            var inputs = List.of("wrong-kind", filter.wide() ? OVERFLOW : "2147483648",
                    filter.wide() ? "-9223372036854775809" : "-2147483649");
            for (boolean export : List.of(false, true)) {
                login(export);
                for (String lang : List.of("en-US", "zh-CN", "en", "zh", "en-US", "", "fr-FR", "en", "en-US-invalid-tag")) {
                    for (String input : inputs) {
                        var field = failure("R37", export, lang, 500, filter.field(), input).get(0);
                        assertEquals(filter.field(), field.getField());
                        checks.add(new Check(field, input, filter.message(lang)));
                    }
                }
            }
        }
        for (var check : checks) {
            String message = check.field().getDefaultMessage();
            assertEquals(check.expected(), message);
            assertNull(check.field().getRejectedValue());
            for (String fragment : List.of(check.input(), "iot.functionLog.", "java.", "typeMismatch", "convert")) {
                assertFalse(message.contains(fragment));
            }
        }
    }

    @Test public void mixedFilterErrorsKeepTheirOrderAndSeparateMessages() throws Exception {
        List<String> expected = new ArrayList<>();
        List<String> actual = new ArrayList<>();
        for (boolean export : List.of(false, true)) {
            login(export);
            for (String lang : List.of("zh-CN", "en-US")) {
                String date = lang.equals("en-US") ? "Enter a valid date or time." : "请输入有效的日期或时间。";
                String id = lang.equals("en-US") ? ID_EN : ID_ZH;
                var begin = failure("R37", export, lang, 500, "mode", "bad-mode", "deviceId", BAD_ID,
                        "beginTime", "2026-02-30");
                var end = failure("R37", export, lang, 500, "userId", OVERFLOW, "endTime", "bad-date", "deviceId", BAD_ID);
                var numbers = failure("R37", export, lang, 500, "userId", OVERFLOW, "resultCode", "bad-code",
                        "mode", "bad-mode", "funType", "wrong-kind");
                assertEquals(List.of("beginTime", "deviceId", "mode"), begin.stream().map(FieldError::getField).toList());
                assertEquals(List.of("deviceId", "endTime", "userId"), end.stream().map(FieldError::getField).toList());
                assertEquals(List.of("funType", "mode", "resultCode", "userId"), numbers.stream().map(FieldError::getField).toList());
                for (var group : List.of(begin, end, numbers)) {
                    for (var field : group) {
                        expected.add(switch (field.getField()) {
                            case "beginTime", "endTime" -> date;
                            case "deviceId" -> id;
                            default -> FILTERS.stream().filter(f -> f.field().equals(field.getField()))
                                    .findFirst().orElseThrow().message(lang);
                        });
                        actual.add(field.getDefaultMessage());
                    }
                }
            }
        }
        assertEquals(expected, actual);
    }

    @Test public void permissionPrecedesBindingAndRecordIdsAreLocalized() throws Exception {
        var expected = new ArrayList<String>();
        var actual = new ArrayList<String>();
        for (boolean export : List.of(false, true)) {
            login(!export);
            for (String lang : List.of("zh-CN", "en-US")) {
                for (var filter : FILTERS) failure("R37", export, lang, 403, filter.field(), "wrong-kind");
                for (String field : List.of("id", "list", "list[0]")) {
                    failure("R48", export, lang, 403, field, "bad-record");
                }
            }
            login(export);
            for (String lang : List.of("zh-CN", "en-US", "", "fr-FR", "en", "zh")) {
                boolean english = lang.equals("en") || lang.equals("en-US");
                String id = english ? "Invalid log record ID format." : "日志记录 ID 格式无效。";
                String list = english ? "Invalid log record ID list." : "日志记录 ID 列表格式无效。";
                for (String field : List.of("id", "list", "list[]", "list[0]", "list[2]")) {
                    for (String value : List.of("bad-record", OVERFLOW)) {
                        var error = failure("R48", export, lang, 500, field, value).get(0);
                        assertEquals(field.equals("list[]") ? "list" : field, error.getField());
                        expected.add(field.equals("id") ? id : list);
                        actual.add(error.getDefaultMessage());
                        if (error.getRejectedValue() != null) actual.add("rejected");
                    }
                }
                var mixed = failure("R48", export, lang, 500,
                        "list[1]", "bad-list", "id", "bad-record", "endTime", "bad-date");
                assertEquals(List.of("endTime", "id", "list[1]"), mixed.stream().map(FieldError::getField).toList());
                expected.addAll(List.of(english ? "Enter a valid date or time." : "请输入有效的日期或时间。", id, list));
                mixed.forEach(error -> actual.add(error.getDefaultMessage()));
            }
        }
        assertEquals(expected, actual);
    }

    @Test public void auxiliaryPropertiesDoNotBecomeFilters() throws Exception {
        var config = new Configuration();
        config.getTypeAliasRegistry().registerAlias(FunctionLog.class);
        String resource = "mapper/iot/FunctionLogMapper.xml";
        try (var xml = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, config, resource, config.getSqlFragments()).parse();
        }
        var mapper = config.getMappedStatement(FunctionLogMapper.class.getName() + ".selectFunctionLogList");
        for (boolean export : List.of(false, true)) {
            login(export);
            for (String value : List.of("", "42")) {
                try (var excel = mockConstruction(ExcelUtil.class)) {
                    when(logs.selectFunctionLogList(any())).thenReturn(List.of());
                    var request = logRequest(export, "en-US", "id", value, "list", value,
                            "replyTime", "bad-date", "createTime", "bad-date", "endTimeExclusive", "2026-01-03");
                    var result = mvc.perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
                    assertNull(result.getResolvedException());
                    var captured = org.mockito.ArgumentCaptor.forClass(FunctionLog.class);
                    verify(logs).selectFunctionLogList(captured.capture());
                    var query = captured.getValue();
                    assertEquals(value.isEmpty() ? null : Long.valueOf(value), query.getId());
                    if (!value.isEmpty()) assertEquals(List.of(42L), query.getList());
                    assertNull(query.getReplyTime());
                    assertNull(query.getCreateTime());
                    assertNull(query.getEndTimeExclusive());
                    assertTrue(mapper.getBoundSql(query).getParameterMappings().isEmpty());
                    assertEquals(export ? 1 : 0, excel.constructed().size());
                    assertNull(PageHelper.getLocalPage());
                    System.out.printf("R48-OK export=%s empty=%s parameters=0%n", export, value.isEmpty());
                    clearInvocations(logs);
                }
            }
        }
    }

    @Test public void numericFilterValuesReachTheMapperBeforePagingOrExport() throws Exception {
        // 只解析原映射，不连接数据源。零值和空值必须按原映射分别保留或省略。
        var config = new Configuration();
        config.getTypeAliasRegistry().registerAlias(FunctionLog.class);
        String resource = "mapper/iot/FunctionLogMapper.xml";
        try (var xml = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, config, resource, config.getSqlFragments()).parse();
        }
        var mapper = config.getMappedStatement(FunctionLogMapper.class.getName() + ".selectFunctionLogList");
        for (boolean export : List.of(false, true)) {
            login(export);
            for (var filter : FILTERS) {
                String min = filter.wide() ? Long.toString(Long.MIN_VALUE) : Integer.toString(Integer.MIN_VALUE);
                String max = filter.wide() ? Long.toString(Long.MAX_VALUE) : Integer.toString(Integer.MAX_VALUE);
                for (String value : new String[]{null, "", " ", "1", "0", "-1", min, max}) {
                    checkFilter(mapper, export, filter.field(), value);
                }
            }
        }
    }

    private void checkFilter(MappedStatement mapper, boolean export, String field, String input) throws Exception {
        String expected = input == null || input.isBlank() ? null : input;
        var request = logRequest(export, "en-US", "pageNum", "2", "pageSize", "1");
        if (input != null) {
            if (export) request.formField(field, input);
            else request.queryParam(field, input);
        }
        var sample = json.createObjectNode();
        sample.put("field", field).put("input", input).put("method", export ? "POST" : "GET");
        // 替身只提供可辨认的行集，分页上下文、真实入参、动态映射与导出实参分别核对。
        var rows = new ArrayList<FunctionLog>();
        for (long id = 1; id <= 3; id++) {
            var row = new FunctionLog();
            row.setId(id);
            rows.add(row);
        }
        when(logs.selectFunctionLogList(any())).thenAnswer(call -> {
            FunctionLog query = call.getArgument(0);
            var fields = new BeanWrapperImpl(query);
            assertEquals(expected, Objects.toString(fields.getPropertyValue(field), null));
            var bound = sample.putObject("bound");
            for (var filter : FILTERS) {
                var value = fields.getPropertyValue(filter.field());
                if (!field.equals(filter.field())) assertNull(value);
                bound.put(filter.field(), Objects.toString(value, null));
            }
            var parameters = mapper.getBoundSql(query).getParameterMappings().stream().map(ParameterMapping::getProperty).toList();
            assertEquals(expected == null ? List.of() : List.of(field), parameters);
            sample.set("parameters", json.valueToTree(parameters));
            if (export) {
                assertNull(PageHelper.getLocalPage());
                return rows;
            }
            Page<FunctionLog> page = PageHelper.getLocalPage();
            assertEquals(2, page.getPageNum());
            assertEquals(1, page.getPageSize());
            page.setTotal(rows.size());
            page.add(rows.get(1));
            return page;
        });
        try (var excel = mockConstruction(ExcelUtil.class)) {
            var result = mvc.perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
            assertNull(result.getResolvedException());
            assertEquals(200, result.getResponse().getStatus());
            verify(logs).selectFunctionLogList(any());
            assertNull(PageHelper.getLocalPage());
            assertEquals(export ? 1 : 0, excel.constructed().size());
            sample.put("queries", mockingDetails(logs).getInvocations().size())
                    .put("workbooks", excel.constructed().size()).put("pageClear", PageHelper.getLocalPage() == null);
            if (export) {
                var calls = mockingDetails(excel.constructed().get(0)).getInvocations();
                assertEquals(1, calls.size());
                var call = calls.iterator().next();
                assertEquals("exportExcel", call.getMethod().getName());
                List<?> exported = call.getArgument(1);
                assertEquals(rows, exported);
                sample.put("exported", exported.size());
            } else {
                var body = json.readTree(result.getResponse().getContentAsByteArray());
                assertEquals(200, body.path("code").asInt());
                assertEquals(3, body.get("total").asInt());
                assertEquals(1, body.get("rows").size());
                assertEquals(2L, body.at("/rows/0/id").asLong());
                sample.put("total", body.get("total").asInt()).put("row", body.at("/rows/0/id").asLong());
            }
            System.out.println("R37-FILTER " + sample);
        }
        reset(logs);
    }
}
