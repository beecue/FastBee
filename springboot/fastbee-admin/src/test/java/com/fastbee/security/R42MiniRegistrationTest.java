package com.fastbee.security;

import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.enums.SocialPlatformType;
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
import com.fastbee.iot.model.RegisterUserInput;
import com.fastbee.iot.model.RegisterUserOutput;
import com.fastbee.iot.service.ISocialPlatformService;
import com.fastbee.iot.service.IToolService;
import com.fastbee.iot.service.impl.ToolServiceImpl;
import com.fastbee.iot.wechat.impl.WeChatServiceImpl;
import com.fastbee.system.domain.SysUserRole;
import com.fastbee.system.mapper.SysUserMapper;
import com.fastbee.system.mapper.SysUserRoleMapper;
import com.fastbee.system.service.ISysUserService;
import com.fastbee.system.service.impl.SysUserServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TimerTask;
import java.util.UUID;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 直接核对免验证码注册的输出，并经小程序入口核对同一服务的调用方。外部请求全部在进程内截获。 */
@RunWith(Parameterized.class)
public class R42MiniRegistrationTest {
    enum Case {
        NO_PLATFORM, NO_CODE, NULL_ACCESS, EMPTY_ACCESS, NULL_PHONE, REJECTED_PHONE, EXISTING,
        EMPTY_NAME, EMPTY_PASSWORD, SHORT_NAME, LONG_NAME, SHORT_PASSWORD, LONG_PASSWORD, MIN_OK, MAX_OK,
        NAME_TAKEN, PHONE_TAKEN, ZERO_ROWS, ZERO_WITH_ID, SAVE_ERROR, NULL_ID, ZERO_ID, NEGATIVE_ID,
        DELETE_ERROR, BATCH_ERROR, SUCCESS
    }

    private static final EnumSet<Case> HTTP_ONLY = EnumSet.range(Case.NO_PLATFORM, Case.EXISTING);
    private static final EnumSet<Case> DIRECT_ONLY = EnumSet.range(Case.EMPTY_NAME, Case.MAX_OK);
    private static final EnumSet<Case> INVALID = EnumSet.of(Case.NULL_ID, Case.ZERO_ID, Case.NEGATIVE_ID);
    private static final EnumSet<Case> ERRORS = EnumSet.of(Case.SAVE_ERROR, Case.DELETE_ERROR, Case.BATCH_ERROR);
    private static final EnumSet<Case> SUCCESS = EnumSet.of(Case.SUCCESS, Case.MIN_OK, Case.MAX_OK);

    @Parameterized.Parameters(name = "{index} http={0} {1} language={2}")
    public static List<Object[]> cases() {
        List<Object[]> cases = new ArrayList<>();
        for (boolean http : List.of(false, true)) {
            for (Case scenario : Case.values()) {
                if ((http ? DIRECT_ONLY : HTTP_ONLY).contains(scenario)) continue;
                for (String language : new String[]{"zh-CN", "en-US", null, "invalid"}) {
                    cases.add(new Object[]{http, scenario, language});
                }
            }
        }
        return cases;
    }

    private final boolean http;
    private final Case scenario;
    private final String language;
    private final List<String> events = new ArrayList<>();
    private final ObjectMapper json = new ObjectMapper();
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final SysUserRoleMapper roles = mock(SysUserRoleMapper.class);
    private final SysLoginService login = mock(SysLoginService.class);
    private final IllegalStateException failure = new IllegalStateException("controlled write failure");
    private final String phone = "0".repeat(11);
    private final String ticket = UUID.randomUUID().toString();
    private final String access = UUID.randomUUID().toString();
    private final String session = UUID.randomUUID().toString();
    private RegisterUserOutput output;
    private Exception thrown;
    private Exception resolved;
    private int status;
    private int code;
    private String message;
    private boolean hasToken;
    private String savedName;

    public R42MiniRegistrationTest(boolean http, Case scenario, String language) {
        this.http = http;
        this.scenario = scenario;
        this.language = language;
    }

    private Long generatedId() {
        return switch (scenario) {
            case ZERO_ROWS, NULL_ID -> null;
            case ZERO_ID -> 0L;
            case NEGATIVE_ID -> -1L;
            default -> http ? 72L : 41L;
        };
    }

    private boolean zeroRows() {
        return scenario == Case.ZERO_ROWS || scenario == Case.ZERO_WITH_ID;
    }

    private boolean english() {
        return "en-US".equals(language);
    }

    // 只记录 Spring 请求的事务动作，角色分配参与同一外层事务。
    private final AbstractPlatformTransactionManager transactions = new AbstractPlatformTransactionManager() {
        @Override protected Object doGetTransaction() { return this; }
        @Override protected boolean isExistingTransaction(Object tx) {
            return TransactionSynchronizationManager.isActualTransactionActive();
        }
        @Override protected void doBegin(Object tx, TransactionDefinition def) { events.add("begin"); }
        @Override protected void doSetRollbackOnly(DefaultTransactionStatus status) { events.add("rollbackOnly"); }
        @Override protected void doRollback(DefaultTransactionStatus status) { events.add("rollback"); }
        @Override protected void doCommit(DefaultTransactionStatus status) { events.add("commit"); }
    };

    private <T> T transactional(Object target, Class<T> type) {
        var advice = new TransactionInterceptor();
        advice.setTransactionManager(transactions);
        advice.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(target);
        proxy.addAdvice((MethodInterceptor) call -> {
            String method = call.getMethod().getName();
            if ("insertUserAuth".equals(method)) {
                Object[] args = call.getArguments();
                events.add("authorize:" + args[0] + ":" + Arrays.toString((Long[]) args[1]));
            }
            if ("registerNoCaptcha".equals(method)) {
                assertEquals(english() ? Locale.US : Locale.SIMPLIFIED_CHINESE, LocaleContextHolder.getLocale());
                try {
                    output = (RegisterUserOutput) call.proceed();
                    return output;
                } catch (RuntimeException error) {
                    thrown = error;
                    throw error;
                }
            }
            Object value = call.proceed();
            if ("registerUser".equals(method)) {
                events.add("saved:" + value + ":" + ((SysUser) call.getArguments()[0]).getUserId());
            }
            return value;
        });
        proxy.addAdvice(advice);
        return type.cast(proxy.getProxy());
    }

    private void prepareWrites() {
        var existing = new SysUser();
        existing.setUserId(19L);
        existing.setUserName(UUID.randomUUID().toString());
        existing.setPassword(UUID.randomUUID().toString());
        when(users.selectUserByPhoneNumber(any())).thenAnswer(call -> {
            assertTrue(phone.equals(call.getArgument(0)));
            events.add("lookup");
            return scenario == Case.EXISTING ? existing : null;
        });
        when(users.checkUserNameUnique(any())).thenAnswer(call -> {
            events.add("name");
            return scenario == Case.NAME_TAKEN ? existing : null;
        });
        when(users.checkPhoneUnique(any())).thenAnswer(call -> {
            events.add("phone");
            return scenario == Case.PHONE_TAKEN ? existing : null;
        });
        when(users.insertUser(any())).thenAnswer(call -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            SysUser user = call.getArgument(0);
            assertNull(user.getUserId());
            assertTrue(phone.equals(user.getPhonenumber()));
            if (http) assertTrue(phone.equals(user.getUserName()));
            savedName = user.getUserName();
            events.add("insert");
            if (scenario == Case.SAVE_ERROR) throw failure;
            user.setUserId(generatedId());
            return zeroRows() ? 0 : 1;
        });
        when(roles.deleteUserRoleByUserId(any())).thenAnswer(call -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            events.add("delete:" + call.getArgument(0, Long.class));
            if (scenario == Case.DELETE_ERROR) throw failure;
            return 0;
        });
        when(roles.batchUserRole(any())).thenAnswer(call -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            List<SysUserRole> batch = call.getArgument(0);
            assertEquals(1, batch.size());
            events.add("batch:" + batch.get(0).getUserId() + ":" + batch.get(0).getRoleId());
            if (scenario == Case.BATCH_ERROR) throw failure;
            return 1;
        });
        when(login.redirectLogin(any(), any(), any())).thenAnswer(call -> {
            boolean known = scenario == Case.EXISTING;
            assertTrue((known ? existing.getUserName() : phone).equals(call.getArgument(0)));
            assertTrue((known ? existing.getPassword() : phone).equals(call.getArgument(1)));
            assertTrue(Objects.equals(language, call.getArgument(2)));
            events.add(known ? "existingLogin" : "newLogin");
            return session;
        });
    }

    // 静态替身没有真实请求的回退路径，验证传递关系时不打印入参。
    private Object exchange(InvocationOnMock call) throws Exception {
        return switch (call.getMethod().getName()) {
            case "sendGet" -> {
                assertEquals(1, call.getArguments().length);
                events.add("access");
                if (scenario == Case.NULL_ACCESS) yield null;
                yield json.writeValueAsString(Map.of("access_token", scenario == Case.EMPTY_ACCESS ? "" : access));
            }
            case "sendPost" -> {
                assertEquals(2, call.getArguments().length);
                assertTrue(call.getArgument(0, String.class).endsWith(access));
                assertTrue(ticket.equals(json.readTree(call.getArgument(1, String.class)).path("code").asText()));
                events.add("fetchPhone");
                if (scenario == Case.NULL_PHONE) yield null;
                if (scenario == Case.REJECTED_PHONE) yield json.writeValueAsString(Map.of("errcode", 1));
                yield json.writeValueAsString(Map.of("errcode", 0, "phone_info", Map.of("phoneNumber", phone)));
            }
            default -> throw new AssertionError("出现未约定的外部请求");
        };
    }

    private void miniLogin(IToolService tool, ISysUserService accounts) throws Exception {
        var platform = mock(ISocialPlatformService.class);
        when(platform.selectSocialPlatformByPlatform(any())).thenAnswer(call -> {
            events.add("platform");
            assertEquals(SocialPlatformType.WECHAT_OPEN_MINI_PROGRAM.getSourceClient(), call.getArgument(0));
            return scenario == Case.NO_PLATFORM ? null : new SocialPlatform();
        });
        var service = new WeChatServiceImpl();
        setField(service, "socialPlatformService", platform);
        setField(service, "sysUserService", accounts);
        setField(service, "sysLoginService", login);
        setField(service, "toolService", tool);
        var controller = new WeChatController();
        setField(controller, "weChatService", service);
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(new SessionAuthenticationFilter(mock(TokenService.class), PermitAllUrlProperties::new))
                .setLocaleResolver(new I18nConfig().localeResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var request = post("/wechat/miniLogin").accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(scenario == Case.NO_CODE ? Map.of() : Map.of("phoneCode", ticket)));
        if (language != null) request.header(Constants.LANGUAGE, language);
        var result = mvc.perform(request).andReturn();
        resolved = result.getResolvedException();
        var response = result.getResponse();
        status = response.getStatus();
        var reply = json.readTree(response.getContentAsByteArray());
        code = reply.required("code").intValue();
        message = reply.required("msg").textValue();
        hasToken = reply.path("data").has(Constants.TOKEN);
        assertFalse(reply.has(Constants.TOKEN));
        if (hasToken) assertTrue(session.equals(reply.path("data").path(Constants.TOKEN).asText()));
        else assertFalse(reply.has("data"));
    }

    private void direct(IToolService tool) {
        var input = new RegisterUserInput();
        input.setUsername(switch (scenario) {
            case EMPTY_NAME -> "";
            case SHORT_NAME -> "a";
            case LONG_NAME -> "a".repeat(21);
            case MIN_OK -> "ab";
            case MAX_OK -> "a".repeat(20);
            default -> phone;
        });
        int length = switch (scenario) {
            case EMPTY_PASSWORD -> 0;
            case SHORT_PASSWORD -> 4;
            case LONG_PASSWORD -> 21;
            case MIN_OK -> 5;
            case MAX_OK -> 20;
            default -> 12;
        };
        input.setPassword(UUID.randomUUID().toString().substring(0, length));
        input.setPhonenumber(phone);
        var request = new MockHttpServletRequest();
        if (language != null) request.addHeader(Constants.LANGUAGE, language);
        var previous = LocaleContextHolder.getLocaleContext();
        try {
            LocaleContextHolder.setLocale(new I18nConfig().localeResolver().resolveLocale(request));
            message = tool.registerNoCaptcha(input).getMsg();
        } catch (RuntimeException error) {
            resolved = error;
            message = error.getMessage();
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }

    private List<String> expectedEvents() {
        List<String> steps = new ArrayList<>();
        if (http) {
            steps.add("platform");
            if (scenario == Case.NO_PLATFORM || scenario == Case.NO_CODE) return steps;
            steps.add("access");
            if (scenario == Case.NULL_ACCESS || scenario == Case.EMPTY_ACCESS) return steps;
            steps.add("fetchPhone");
            if (scenario == Case.NULL_PHONE || scenario == Case.REJECTED_PHONE) return steps;
            steps.add("lookup");
            if (scenario == Case.EXISTING) {
                steps.add("existingLogin");
                return steps;
            }
        }
        steps.add("begin");
        if (DIRECT_ONLY.contains(scenario) && !SUCCESS.contains(scenario)) {
            steps.add("commit");
            return steps;
        }
        steps.add("name");
        if (scenario != Case.NAME_TAKEN) steps.add("phone");
        if (scenario == Case.NAME_TAKEN || scenario == Case.PHONE_TAKEN) {
            steps.add("commit");
            return steps;
        }
        steps.add("insert");
        if (scenario != Case.SAVE_ERROR) {
            Long id = generatedId();
            steps.add("saved:" + !zeroRows() + ":" + id);
            if (!zeroRows() && !INVALID.contains(scenario)) {
                steps.add("authorize:" + id + ":[3]");
                steps.add("delete:" + id);
                if (scenario != Case.DELETE_ERROR) steps.add("batch:" + id + ":3");
                steps.add(SUCCESS.contains(scenario) ? "successLog" : "rollbackOnly");
            }
        }
        steps.add(ERRORS.contains(scenario) || INVALID.contains(scenario) ? "rollback" : "commit");
        if (http && SUCCESS.contains(scenario)) steps.add("newLogin");
        return steps;
    }

    private String expectedMessage(boolean en) {
        return switch (scenario) {
            case NO_PLATFORM -> en ? "Please configure WeChat public platform mini program information first!" :
                    "请先配置微信公众平台小程序信息！";
            case NO_CODE, NULL_PHONE, REJECTED_PHONE -> en ?
                    "Failed to obtain user's mobile phone number credentials, please log in again!" : "用户手机号凭证获取失败，请重新登录！";
            case NULL_ACCESS, EMPTY_ACCESS -> en ? "Failed to obtain user credentials, please log in again!" :
                    "用户凭证获取失败，请重新登录！";
            case EMPTY_NAME -> en ? "Please enter a username." : "用户名不能为空";
            case EMPTY_PASSWORD -> en ? "Please enter a password." : "用户密码不能为空";
            case SHORT_NAME, LONG_NAME -> en ? "Username must be 2 to 20 characters long." : "账户长度必须在2到20个字符之间";
            case SHORT_PASSWORD, LONG_PASSWORD -> en ? "Password must be 5 to 20 characters long." : "密码长度必须在5到20个字符之间";
            case NAME_TAKEN -> en ? "This account already exists." : "注册账号已存在";
            case PHONE_TAKEN -> en ? "This phone number is already registered." : "注册手机号码已存在";
            case ZERO_ROWS, ZERO_WITH_ID, NULL_ID, ZERO_ID, NEGATIVE_ID ->
                    en ? "Registration failed. Please contact your system administrator." : "注册失败,请联系系统管理人员";
            case SAVE_ERROR, DELETE_ERROR, BATCH_ERROR -> failure.getMessage();
            case EXISTING, SUCCESS, MIN_OK, MAX_OK -> http ? "操作成功" : "";
        };
    }

    // 只允许已知公开文案进入诊断，旧版本的重复提示只保留是否回显的判断。
    private String safe(String value) {
        if (value == null || value.isEmpty() || value.equals("操作成功")) return value;
        if (value.equals(expectedMessage(true)) || value.equals(expectedMessage(false))) return value;
        return value.contains(phone) ? "[含完整号码，已隐藏]" : "[未识别的消息]";
    }

    private void verifyResult() throws Exception {
        var report = new LinkedHashMap<String, Object>();
        report.put("entry", http ? "miniLogin" : "direct");
        report.put("scenario", scenario);
        report.put("language", language);
        report.put("events", events);
        report.put("returned", output != null);
        report.put("id", output == null ? null : output.getSysUserId());
        report.put("outputMessage", output == null ? null : safe(output.getMsg()));
        report.put("thrown", thrown == null ? "" : thrown.getClass().getSimpleName());
        report.put("exception", resolved == null ? "" : resolved.getClass().getSimpleName());
        report.put("message", safe(message));
        if (http) {
            report.put("http", status);
            report.put("code", code);
            report.put("hasToken", hasToken);
        }
        System.out.println("R42-MINI " + json.writeValueAsString(report));

        boolean registered = SUCCESS.contains(scenario);
        boolean ok = registered || scenario == Case.EXISTING;
        boolean rollback = INVALID.contains(scenario) || ERRORS.contains(scenario);
        assertEquals(expectedEvents(), events);
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertTrue(expectedMessage(english()).equals(message));
        if (http) {
            assertEquals(200, status);
            assertEquals(ok ? 200 : 500, code);
            assertEquals(ok, hasToken);
        }
        if (rollback) {
            assertNull(output);
            assertSame(thrown, resolved);
            if (INVALID.contains(scenario)) assertTrue(thrown instanceof ServiceException);
            else assertSame(failure, thrown);
        } else {
            assertNull(thrown);
            if (http && !ok) assertTrue(resolved instanceof ServiceException);
            else assertNull(resolved);
            if (HTTP_ONLY.contains(scenario)) {
                assertNull(output);
            } else {
                assertNotNull(output);
                assertEquals(registered ? generatedId() : null, output.getSysUserId());
                assertTrue((registered ? "" : expectedMessage(english())).equals(output.getMsg()));
            }
        }
        if (!registered && scenario != Case.DELETE_ERROR && scenario != Case.BATCH_ERROR) verifyNoInteractions(roles);
        if (!http || !ok) verifyNoInteractions(login);
    }

    @Test
    public void miniRegistration() throws Exception {
        prepareWrites();
        var system = new SysUserServiceImpl();
        setField(system, "userMapper", users);
        setField(system, "userRoleMapper", roles);
        var accounts = transactional(system, ISysUserService.class);
        var target = new ToolServiceImpl();
        setField(target, "userService", accounts);
        setField(target, "userMapper", users);
        var tool = transactional(target, IToolService.class);

        try (TestMessages ignored = new TestMessages();
             var external = mockStatic(HttpUtils.class, this::exchange);
             var async = mockStatic(AsyncManager.class);
             var factory = mockStatic(AsyncFactory.class, call -> {
                 assertEquals("recordLogininfor", call.getMethod().getName());
                 assertTrue(savedName != null && savedName.equals(call.getArgument(0)));
                 assertTrue(Constants.REGISTER.equals(call.getArgument(1)));
                 assertTrue((english() ? "Registration is successful" : "注册成功").equals(call.getArgument(2)));
                 return mock(TimerTask.class);
             })) {
            var manager = mock(AsyncManager.class);
            async.when(AsyncManager::me).thenReturn(manager);
            doAnswer(call -> {
                events.add("successLog");
                return null;
            }).when(manager).execute(any(TimerTask.class));
            if (http) miniLogin(tool, accounts);
            else direct(tool);
            verifyResult();
            if (!SUCCESS.contains(scenario)) {
                factory.verifyNoInteractions();
                verifyNoInteractions(manager);
            }
            if (!http) external.verifyNoInteractions();
        }
    }
}
