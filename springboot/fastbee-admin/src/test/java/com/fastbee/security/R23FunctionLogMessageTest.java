package com.fastbee.security;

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
import com.fastbee.iot.service.IFunctionLogService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.pagehelper.PageHelper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindException;

import java.util.ArrayList;
import java.util.List;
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
        TestSaToken.clear();
        String grant = export ? "iot:log:export" : "iot:log:list";
        SysUser user = new SysUser(44L);
        user.setDeptId(77L);
        SysRole role = new SysRole();
        role.setDataScope("1");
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
}
