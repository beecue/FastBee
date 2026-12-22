package com.fastbee.security;

import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.http.HttpUtils;
import com.fastbee.data.controller.wechat.WeChatController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.manager.AsyncManager;
import com.fastbee.framework.manager.factory.AsyncFactory;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.SocialPlatform;
import com.fastbee.iot.service.ISocialPlatformService;
import com.fastbee.iot.service.impl.ToolServiceImpl;
import com.fastbee.iot.wechat.impl.WeChatServiceImpl;
import com.fastbee.system.mapper.SysUserMapper;
import com.fastbee.system.service.ISysUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TimerTask;
import java.util.UUID;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 合成外部原始响应，检查两次外部调用和后续业务之间的停止条件。只输出计数及判断结果。 */
@RunWith(Parameterized.class)
public class R43MiniResponseTest {
    enum Case {
        ACCESS_EMPTY, ACCESS_BLANK, ACCESS_INVALID, ACCESS_ARRAY, ACCESS_MISSING, ACCESS_WHITESPACE,
        ACCESS_FAILURE, ACCESS_CODE_INVALID, ACCESS_WRONG_TYPE,
        PHONE_EMPTY, PHONE_BLANK, PHONE_INVALID, CODE_MISSING, CODE_NULL, CODE_FAILURE,
        INFO_MISSING, INFO_NULL, INFO_WRONG_TYPE, NUMBER_MISSING, NUMBER_NULL, NUMBER_EMPTY,
        NUMBER_BLANK, NUMBER_WRONG_TYPE,
        EXISTING, NEW_USER, LOOKUP_ERROR, ZERO_ROWS, SAVE_ERROR, ROLE_ERROR, LOGIN_ERROR
    }

    private static final EnumSet<Case> ACCESS = EnumSet.range(Case.ACCESS_EMPTY, Case.ACCESS_WRONG_TYPE);
    private static final EnumSet<Case> PHONE = EnumSet.range(Case.PHONE_EMPTY, Case.NUMBER_WRONG_TYPE);
    private static final EnumSet<Case> BUSINESS = EnumSet.of(Case.LOOKUP_ERROR, Case.SAVE_ERROR,
            Case.ROLE_ERROR, Case.LOGIN_ERROR);

    @Parameterized.Parameters(name = "{index} {0} language={1}")
    public static List<Object[]> cases() {
        List<Object[]> rows = new ArrayList<>();
        for (Case scenario : Case.values()) {
            for (String language : new String[]{"zh-CN", "en-US", null, "invalid"}) {
                rows.add(new Object[]{scenario, language});
            }
        }
        return rows;
    }

    private final Case scenario;
    private final String language;
    private final ObjectMapper json = new ObjectMapper();
    private final List<String> events = new ArrayList<>();
    private final String marker = UUID.randomUUID().toString();
    private final String access = UUID.randomUUID().toString();
    private final String session = UUID.randomUUID().toString();
    private final String number = "  " + marker.substring(0, 8) + "  ";
    private final ServiceException business = new ServiceException("controlled business failure");
    private final ISysUserService users = mock(ISysUserService.class);
    private final SysUserMapper mapper = mock(SysUserMapper.class);
    private final SysLoginService login = mock(SysLoginService.class);

    public R43MiniResponseTest(Case scenario, String language) {
        this.scenario = scenario;
        this.language = language;
    }

    private String credentialResponse() throws Exception {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("access_token", access);
        switch (scenario) {
            case ACCESS_EMPTY -> { return ""; }
            case ACCESS_BLANK -> { return " \t\n"; }
            case ACCESS_INVALID -> { return "{" + marker; }
            case ACCESS_ARRAY -> { return json.writeValueAsString(List.of(marker)); }
            case ACCESS_MISSING -> result.clear();
            case ACCESS_WHITESPACE -> result.put("access_token", " \t ");
            case ACCESS_FAILURE -> result.put("errcode", 1);
            case ACCESS_CODE_INVALID -> result.put("errcode", marker);
            case ACCESS_WRONG_TYPE -> result.put("access_token", Map.of("value", marker));
            case EXISTING -> result.put("errcode", 0);
            case NEW_USER -> result.put("errcode", "0");
            default -> { } // 正常取凭据允许省略错误码
        }
        return json.writeValueAsString(result);
    }

    private String phoneResponse() throws Exception {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("phoneNumber", number);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("errcode", scenario == Case.EXISTING ? "0" : 0);
        result.put("phone_info", info);
        switch (scenario) {
            case PHONE_EMPTY -> { return ""; }
            case PHONE_BLANK -> { return " \t\n"; }
            case PHONE_INVALID -> { return "{" + marker; }
            case CODE_MISSING -> result.remove("errcode");
            case CODE_NULL -> result.put("errcode", null);
            case CODE_FAILURE -> result.put("errcode", 1);
            case INFO_MISSING -> result.remove("phone_info");
            case INFO_NULL -> result.put("phone_info", null);
            case INFO_WRONG_TYPE -> result.put("phone_info", marker);
            case NUMBER_MISSING -> info.clear();
            case NUMBER_NULL -> info.put("phoneNumber", null);
            case NUMBER_EMPTY -> info.put("phoneNumber", "");
            case NUMBER_BLANK -> info.put("phoneNumber", " \t ");
            case NUMBER_WRONG_TYPE -> info.put("phoneNumber", Map.of("value", marker));
            default -> { }
        }
        return json.writeValueAsString(result);
    }

    private Object exchange(InvocationOnMock call) throws Exception {
        return switch (call.getMethod().getName()) {
            case "sendGet" -> {
                events.add("credential");
                yield credentialResponse();
            }
            case "sendPost" -> {
                events.add("phone");
                if (!ACCESS.contains(scenario)) {
                    assertTrue(call.getArgument(0, String.class).endsWith(access));
                    assertTrue(marker.equals(json.readTree(call.getArgument(1, String.class)).path("code").asText()));
                }
                yield phoneResponse();
            }
            default -> throw new AssertionError("未约定的请求");
        };
    }

    private WeChatController controller() {
        var platform = mock(ISocialPlatformService.class);
        when(platform.selectSocialPlatformByPlatform(any())).thenReturn(new SocialPlatform());
        boolean invalid = ACCESS.contains(scenario) || PHONE.contains(scenario);
        boolean existing = scenario == Case.EXISTING || scenario == Case.LOGIN_ERROR;
        var account = new SysUser();
        account.setUserName(UUID.randomUUID().toString());
        account.setPassword(UUID.randomUUID().toString());
        when(users.selectUserByPhoneNumber(any())).thenAnswer(call -> {
            events.add("lookup");
            if (scenario == Case.LOOKUP_ERROR) throw business;
            if (!invalid) assertTrue(number.equals(call.getArgument(0)));
            return existing || invalid ? account : null;
        });
        when(users.checkUserNameUnique(any())).thenAnswer(call -> {
            events.add("register");
            return true;
        });
        when(users.registerUser(any())).thenAnswer(call -> {
            events.add("save");
            if (scenario == Case.SAVE_ERROR) throw business;
            SysUser user = call.getArgument(0);
            assertTrue(number.equals(user.getUserName()) && number.equals(user.getPhonenumber()));
            user.setUserId(37L);
            return scenario != Case.ZERO_ROWS;
        });
        doAnswer(call -> {
            events.add("role");
            assertEquals(Long.valueOf(37), call.getArgument(0));
            assertArrayEquals(new Long[]{3L}, call.getArgument(1, Long[].class));
            if (scenario == Case.ROLE_ERROR) throw business;
            return null;
        }).when(users).insertUserAuth(any(), any());
        when(login.redirectLogin(any(), any(), any())).thenAnswer(call -> {
            events.add("login");
            if (scenario == Case.LOGIN_ERROR) throw business;
            if (!invalid) {
                assertTrue((existing ? account.getUserName() : number).equals(call.getArgument(0)));
                assertTrue((existing ? account.getPassword() : number).equals(call.getArgument(1)));
                assertTrue(Objects.equals(language, call.getArgument(2)));
            }
            return session;
        });
        var tool = new ToolServiceImpl();
        setField(tool, "userService", users);
        setField(tool, "userMapper", mapper);
        var service = new WeChatServiceImpl();
        setField(service, "socialPlatformService", platform);
        setField(service, "sysUserService", users);
        setField(service, "sysLoginService", login);
        setField(service, "toolService", tool);
        var controller = new WeChatController();
        setField(controller, "weChatService", service);
        return controller;
    }

    private List<String> expectedEvents() {
        List<String> calls = new ArrayList<>();
        calls.add("credential");
        if (ACCESS.contains(scenario)) return calls;
        calls.add("phone");
        if (PHONE.contains(scenario)) return calls;
        calls.add("lookup");
        if (scenario == Case.LOOKUP_ERROR) return calls;
        if (scenario != Case.EXISTING && scenario != Case.LOGIN_ERROR) {
            calls.addAll(List.of("register", "save"));
            if (scenario == Case.ZERO_ROWS || scenario == Case.SAVE_ERROR) return calls;
            calls.add("role");
            if (scenario == Case.ROLE_ERROR) return calls;
            calls.add("successLog");
        }
        calls.add("login");
        return calls;
    }

    private String expectedMessage() {
        boolean en = "en-US".equals(language);
        if (ACCESS.contains(scenario)) return en ? "Failed to obtain user credentials, please log in again!" :
                "用户凭证获取失败，请重新登录！";
        if (PHONE.contains(scenario)) return en ? "Failed to obtain user's mobile phone number credentials, please log in again!" :
                "用户手机号凭证获取失败，请重新登录！";
        if (scenario == Case.ZERO_ROWS) return en ? "Registration failed. Please contact your system administrator." :
                "注册失败,请联系系统管理人员";
        return BUSINESS.contains(scenario) ? business.getMessage() : "操作成功";
    }

    @Test
    public void responses() throws Exception {
        try (TestMessages ignored = new TestMessages();
             var external = mockStatic(HttpUtils.class, this::exchange);
             var async = mockStatic(AsyncManager.class);
             var factory = mockStatic(AsyncFactory.class, call -> mock(TimerTask.class))) {
            var manager = mock(AsyncManager.class);
            async.when(AsyncManager::me).thenReturn(manager);
            doAnswer(call -> {
                events.add("successLog");
                return null;
            }).when(manager).execute(any(TimerTask.class));
            var mvc = MockMvcBuilders.standaloneSetup(controller())
                    .addFilters(new SessionAuthenticationFilter(mock(TokenService.class), PermitAllUrlProperties::new))
                    .setLocaleResolver(new I18nConfig().localeResolver())
                    .setControllerAdvice(new GlobalExceptionHandler()).build();
            var request = post("/wechat/miniLogin").accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("phoneCode", marker)));
            if (language != null) request.header(Constants.LANGUAGE, language);
            var result = mvc.perform(request).andReturn();
            var response = result.getResponse();
            var reply = json.readTree(response.getContentAsByteArray());
            var error = result.getResolvedException();
            boolean success = scenario == Case.EXISTING || scenario == Case.NEW_USER;
            boolean matches = expectedMessage().equals(reply.path("msg").textValue());
            boolean token = reply.path("data").has(Constants.TOKEN);
            boolean clean = error == null || (error instanceof ServiceException service &&
                    expectedMessage().equals(service.getMessage()) && service.getCause() == null &&
                    service.getSuppressed().length == 0 && service.getDetailMessage() == null);
            var report = new LinkedHashMap<String, Object>();
            report.put("scenario", scenario);
            report.put("language", language);
            report.put("events", events);
            report.put("http", response.getStatus());
            report.put("code", reply.path("code").asInt());
            report.put("expectedMessage", matches);
            report.put("hasToken", token);
            report.put("cleanException", clean);
            report.put("serviceException", error instanceof ServiceException);
            report.put("originalBusinessError", error == business);
            System.out.println("R43-MINI " + json.writeValueAsString(report));

            assertEquals(expectedEvents(), events);
            assertEquals(200, response.getStatus());
            assertEquals(success ? 200 : 500, reply.required("code").intValue());
            assertTrue(matches && clean);
            assertEquals(success, token);
            assertFalse(reply.has(Constants.TOKEN));
            if (success) {
                assertNull(error);
                assertTrue(session.equals(reply.path("data").path(Constants.TOKEN).textValue()));
            } else {
                assertTrue(error instanceof ServiceException);
                assertFalse(reply.has("data"));
                assertEquals(2, reply.size());
                if (BUSINESS.contains(scenario)) assertSame(business, error);
            }
            if (ACCESS.contains(scenario) || PHONE.contains(scenario)) {
                verifyNoInteractions(users, mapper, login, manager);
                factory.verifyNoInteractions();
            }
        }
    }
}
