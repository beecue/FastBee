package com.fastbee.security;

import com.fastbee.common.constant.CacheConstants;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.BindRegisterBody;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.exception.user.CaptchaException;
import com.fastbee.common.exception.user.CaptchaExpireException;
import com.fastbee.data.controller.SocialLoginController;
import com.fastbee.data.controller.ToolController;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.SocialUser;
import com.fastbee.iot.model.RegisterUserInput;
import com.fastbee.iot.model.login.BindIdValue;
import com.fastbee.iot.service.ISocialUserService;
import com.fastbee.iot.service.impl.SocialLoginServiceImpl;
import com.fastbee.iot.service.impl.ToolServiceImpl;
import com.fastbee.system.mapper.SysUserMapper;
import com.fastbee.system.service.ISysConfigService;
import com.fastbee.system.service.ISysUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.mockito.invocation.Invocation;
import org.springframework.beans.BeanUtils;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

/** 走匿名请求过滤器、两个真实控制器及共用服务。外部依赖和异步调度均留在进程内。 */
@RunWith(Parameterized.class)
public class R34RegistrationI18nTest {
    enum Case {
        EMPTY_NAME, EMPTY_PASSWORD, SHORT_NAME, LONG_NAME, SHORT_PASSWORD, LONG_PASSWORD,
        NAME_TAKEN, PHONE_TAKEN, SAVE_FAILED, ROLE_EXCEPTION, CLOSED, EXPIRED,
        BAD_CAPTCHA, EXPIRED_CAPTCHA, NO_CAPTCHA, MIN_OK, MAX_OK
    }

    @Parameterized.Parameters(name = "{index} binding={0} {1} language={2} lang={3}")
    public static List<Object[]> cases() {
        List<Object[]> rows = new ArrayList<>();
        for (boolean binding : List.of(false, true)) {
            for (Case scenario : Case.values()) {
                if (!binding && scenario == Case.EXPIRED) continue;
                rows.add(new Object[]{binding, scenario, "zh-CN", null, false});
                rows.add(new Object[]{binding, scenario, "en-US", null, true});
            }
            for (String tag : new String[]{"zh", "en", null, "bad", "en-US-too-long-to-accept", " EN-us "}) {
                rows.add(new Object[]{binding, Case.NAME_TAKEN, tag, null, "en".equals(tag) || " EN-us ".equals(tag)});
            }
            rows.add(new Object[]{binding, Case.PHONE_TAKEN, " ", "en", true});
            rows.add(new Object[]{binding, Case.PHONE_TAKEN, "zh", "en", false});
            rows.add(new Object[]{binding, Case.PHONE_TAKEN, "invalid", "en", false});
        }
        return rows;
    }

    private final boolean binding;
    private final Case scenario;
    private final String language;
    private final String query;
    private final boolean english;
    private final RedisCache cache = mock(RedisCache.class);
    private final ISysConfigService config = mock(ISysConfigService.class);
    private final ISysUserService users = mock(ISysUserService.class);
    private final SysUserMapper mapper = mock(SysUserMapper.class);
    private final ISocialUserService links = mock(ISocialUserService.class);
    private final SysLoginService login = mock(SysLoginService.class);
    private final ToolController ordinary = new ToolController();
    private final SocialLoginController linked = new SocialLoginController();
    private final BindRegisterBody input = new BindRegisterBody();
    private final String bindKey = SocialLoginServiceImpl.BIND_REDIS_KEY + random();
    private final String captchaKey = CacheConstants.CAPTCHA_CODE_KEY + random();
    private AjaxResult result;
    private String exception = "";

    public R34RegistrationI18nTest(boolean binding, Case scenario, String language, String query, boolean english) {
        this.binding = binding;
        this.scenario = scenario;
        this.language = language;
        this.query = query;
        this.english = english;
    }

    private static String random() {
        return UUID.randomUUID().toString();
    }

    private void prepare() {
        ToolServiceImpl registration = new ToolServiceImpl();
        setField(registration, "configService", config);
        setField(registration, "redisCache", cache);
        setField(registration, "userService", users);
        setField(registration, "userMapper", mapper);
        setField(ordinary, "toolService", registration);

        SocialLoginServiceImpl social = new SocialLoginServiceImpl();
        setField(social, "toolService", registration);
        setField(social, "iSysConfigService", config);
        setField(social, "redisCache", cache);
        setField(social, "iSocialUserService", links);
        setField(social, "iSysUserService", users);
        setField(social, "sysLoginService", login);
        setField(linked, "iSocialLoginService", social);

        input.setBindId(bindKey.substring(SocialLoginServiceImpl.BIND_REDIS_KEY.length()));
        input.setUuid(captchaKey.substring(CacheConstants.CAPTCHA_CODE_KEY.length()));
        input.setCode(random());
        input.setUsername(switch (scenario) {
            case EMPTY_NAME -> "";
            case SHORT_NAME -> "a";
            case LONG_NAME -> "a".repeat(21);
            case MIN_OK -> "ab";
            case MAX_OK -> "a".repeat(20);
            default -> "demo'O{1}";
        });
        int length = switch (scenario) {
            case EMPTY_PASSWORD -> 0;
            case SHORT_PASSWORD -> 4;
            case LONG_PASSWORD -> 21;
            case MIN_OK -> 5;
            case MAX_OK -> 20;
            default -> 12;
        };
        input.setPassword(random().substring(0, length));
        input.setPhonenumber("10000000000");

        when(config.selectConfigByKey("sys.account.registerUser")).thenReturn(String.valueOf(scenario != Case.CLOSED));
        when(config.selectCaptchaEnabled()).thenReturn(scenario != Case.NO_CAPTCHA);
        when(cache.getCacheObject(bindKey)).thenReturn(new BindIdValue(),
                scenario == Case.EXPIRED ? null : new BindIdValue());
        when(cache.getCacheObject(captchaKey)).thenReturn(switch (scenario) {
            case EXPIRED_CAPTCHA -> null;
            case BAD_CAPTCHA -> random();
            default -> input.getCode();
        });
        when(links.selectSocialUserList(any())).thenReturn(List.of(new SocialUser()));
        when(users.checkUserNameUnique(any())).thenReturn(scenario != Case.NAME_TAKEN);
        when(mapper.checkPhoneUnique(input.getPhonenumber())).thenReturn(scenario == Case.PHONE_TAKEN ? new SysUser() : null);
        when(users.registerUser(any())).thenAnswer(call -> {
            if (scenario == Case.SAVE_FAILED || scenario == Case.ROLE_EXCEPTION) return false;
            call.<SysUser>getArgument(0).setUserId(17L);
            return true;
        });
        if (scenario == Case.ROLE_EXCEPTION) {
            doThrow(new IllegalStateException()).when(users).insertUserAuth(isNull(), any(Long[].class));
        }
        SysUser account = new SysUser();
        account.setUserName(input.getUsername());
        account.setUserId(17L);
        when(users.selectUserByUserName(input.getUsername())).thenReturn(account);
        when(login.redirectLogin(eq(input.getUsername()), isNull(), eq(language))).thenReturn(random());
    }

    private void submit(MockHttpServletRequest request) {
        try {
            if (binding) {
                result = linked.bindRegister(request, input);
            } else {
                RegisterUserInput body = new RegisterUserInput();
                BeanUtils.copyProperties(input, body);
                result = ordinary.register(body);
            }
        } catch (CaptchaException | CaptchaExpireException failure) {
            exception = failure.getClass().getSimpleName();
            result = new GlobalExceptionHandler().handleRuntimeException(failure, request);
        }
    }

    // 分开核对验证码与绑定记录的读取和删除，不输出键值或登录数据。
    private String call(Invocation invocation) {
        String name = invocation.getMethod().getName();
        if (invocation.getMock() != cache) return name;
        Object key = invocation.getArgument(0);
        assertTrue(bindKey.equals(key) || captchaKey.equals(key));
        return name + (bindKey.equals(key) ? ".binding" : ".captcha");
    }

    private List<String> expectedCalls() {
        List<String> calls = new ArrayList<>();
        if (binding) {
            if (scenario == Case.EXPIRED) calls.add("getCacheObject.binding");
            calls.add("selectConfigByKey");
            if (scenario == Case.CLOSED) return calls;
            calls.add("getCacheObject.binding");
            if (scenario == Case.EXPIRED) return calls;
            calls.add("selectSocialUserList");
        }
        calls.add("selectCaptchaEnabled");
        if (scenario != Case.NO_CAPTCHA) calls.addAll(List.of("getCacheObject.captcha", "deleteObject.captcha"));
        switch (scenario) {
            case EMPTY_NAME, EMPTY_PASSWORD, SHORT_NAME, LONG_NAME, SHORT_PASSWORD, LONG_PASSWORD,
                    BAD_CAPTCHA, EXPIRED_CAPTCHA -> { return calls; }
        }
        calls.add("checkUserNameUnique");
        if (scenario == Case.NAME_TAKEN) return calls;
        calls.add("checkPhoneUnique");
        if (scenario == Case.PHONE_TAKEN) return calls;
        calls.add("registerUser");
        // 两组均返回失败，即使角色替身会抛错也不应调用它。
        if (scenario == Case.SAVE_FAILED || scenario == Case.ROLE_EXCEPTION) return calls;
        calls.add("insertUserAuth");
        if (binding) {
            calls.addAll(List.of("selectUserByUserName", "updateSocialUser", "deleteObject.binding", "redirectLogin"));
        }
        return calls;
    }

    private String expectedMessage() {
        String name = input.getUsername();
        return switch (scenario) {
            case EMPTY_NAME -> english ? "Please enter a username." : "用户名不能为空";
            case EMPTY_PASSWORD -> english ? "Please enter a password." : "用户密码不能为空";
            case SHORT_NAME, LONG_NAME -> english ? "Username must be 2 to 20 characters long." : "账户长度必须在2到20个字符之间";
            case SHORT_PASSWORD, LONG_PASSWORD -> english ? "Password must be 5 to 20 characters long." : "密码长度必须在5到20个字符之间";
            case NAME_TAKEN -> english ? "The username '" + name + "' is already taken." : "保存用户'" + name + "'失败，注册账号已存在";
            case PHONE_TAKEN -> english ? "Cannot register '" + name + "'. This phone number is already in use." :
                    "保存用户'" + name + "'失败，注册手机号码已存在";
            case SAVE_FAILED, ROLE_EXCEPTION -> english ? "Registration failed. Please contact your system administrator." : "注册失败,请联系系统管理人员";
            case CLOSED -> binding ? (english ? "The current system does not have the registration function enabled!" :
                    "当前系统没有开启注册功能！") : null;
            case EXPIRED -> english ? "The link has expired. Start linking again or create a regular account." : "绑定请求已失效，请重新发起绑定或继续普通注册。";
            case BAD_CAPTCHA -> english ? "The verification code is incorrect" : "验证码错误";
            case EXPIRED_CAPTCHA -> english ? "The verification code has expired" : "验证码已失效";
            default -> null;
        };
    }

    @Test
    public void requestLanguageAndRegistrationEffects() throws Exception {
        prepare();
        MockHttpServletRequest request = new MockHttpServletRequest("POST",
                binding ? "/auth/bind/register" : "/iot/tool/register");
        request.setRemoteAddr("192.0.2.17");
        if (language != null) request.addHeader(Constants.LANGUAGE, language);
        if (query != null) request.setParameter("lang", query);
        var previous = LocaleContextHolder.getLocaleContext();
        var attributes = RequestContextHolder.getRequestAttributes();
        var filter = new SessionAuthenticationFilter(mock(TokenService.class), PermitAllUrlProperties::new);
        try (TestMessages ignored = new TestMessages()) {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            LocaleContextHolder.setLocale(Locale.FRANCE);
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
                assertEquals(english ? Locale.US : Locale.SIMPLIFIED_CHINESE, LocaleContextHolder.getLocale());
                if (scenario == Case.EXPIRED) assertTrue(input.getBindId().equals(linked.checkBindId(input.getBindId()).get("msg")));
                submit(request);
            });
            assertEquals(Locale.FRANCE, LocaleContextHolder.getLocale());
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
            RequestContextHolder.setRequestAttributes(attributes);
        }
        List<String> calls = Stream.of(config, cache, users, mapper, links, login)
                .flatMap(mock -> mockingDetails(mock).getInvocations().stream())
                .sorted(Comparator.comparingInt(Invocation::getSequenceNumber)).map(this::call).toList();
        assertEquals(expectedCalls(), calls);
        if (calls.contains("insertUserAuth")) {
            verify(users).insertUserAuth(17L, new Long[]{3L});
        }
        assertEquals(switch (scenario) {
            case BAD_CAPTCHA -> "CaptchaException";
            case EXPIRED_CAPTCHA -> "CaptchaExpireException";
            default -> "";
        }, exception);
        String expected = expectedMessage();
        assertNotNull(result);
        assertEquals(expected == null ? 200 : scenario == Case.EXPIRED ? 409 : 500, result.get("code"));
        assertEquals(binding && expected == null, result.get(Constants.TOKEN) != null);
        // 仅输出真实失败回执。成功只记录业务码，不输出令牌或绑定标识。
        Map<?, ?> reply = expected == null ? Map.of("code", result.get("code")) : result;
        if (expected != null) {
            assertEquals(java.util.Set.of("code", "msg"), reply.keySet());
            String message = (String) reply.get("msg");
            for (String value : List.of(input.getCode(), input.getUuid(), input.getBindId(), input.getPassword())) {
                if (!value.isEmpty()) assertFalse(message.contains(value));
            }
        }
        System.out.println("R34-JAVA " + new ObjectMapper().writeValueAsString(Map.of(
                "binding", binding, "scenario", scenario, "language", String.valueOf(language), "query", String.valueOf(query),
                "locale", english ? "en-US" : "zh-CN", "calls", calls, "exception", exception, "reply", reply)));
        if (expected != null) assertEquals(expected, result.get("msg"));
    }
}
