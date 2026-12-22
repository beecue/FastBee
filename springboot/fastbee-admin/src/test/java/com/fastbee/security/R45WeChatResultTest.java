package com.fastbee.security;

import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.http.HttpUtils;
import com.fastbee.data.controller.SocialLoginController;
import com.fastbee.data.controller.wechat.WeChatController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.SocialPlatform;
import com.fastbee.iot.domain.SocialUser;
import com.fastbee.iot.service.ISocialPlatformService;
import com.fastbee.iot.service.ISocialUserService;
import com.fastbee.iot.service.impl.SocialLoginServiceImpl;
import com.fastbee.iot.wechat.impl.WeChatServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.fastbee.iot.service.impl.SocialLoginServiceImpl.LOGIN_ERROR_MSG_REDIS_KEY;
import static com.fastbee.iot.service.impl.SocialLoginServiceImpl.WX_BIND_REDIS_KEY;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** 串联真实回调、重定向与两种查询。只输出公开提示和脱敏断言。 */
@RunWith(Parameterized.class)
public class R45WeChatResultTest {
    private enum Case {
        MISSING, SUCCESS, ZERO, REQUEST_EXPIRED, RESULT_EXPIRED, STILL_VALID,
        UNCONFIGURED, CANCEL, ALREADY, CONFLICT, INFO_ERROR, CROSS_ACCOUNT, CROSS_REJECTED, CROSS_ZERO,
        ANONYMOUS, PASSWORD, READ_ERROR, WRITE_ERROR, EMPTY, OMITTED, BAD_TYPE, BAD_STATE, NO_OWNER,
        WRONG_OWNER, EXTRA_FIELDS, GENERIC_WITH_OWNER, OLD_SUCCESS, OLD_ERROR, SOCIAL_ID,
        SOCIAL_PRESENT, SOCIAL_EMPTY, SOCIAL_BIND_ID, REPEAT, SESSION_LANGUAGE
    }

    @Parameterized.Parameters(name = "{index} {0} language={1}")
    public static List<Object[]> inputs() {
        var rows = new ArrayList<Object[]>();
        for (Case item : Case.values()) {
            for (String locale : new String[]{"en-US", "zh-CN", null, "invalid"}) {
                rows.add(new Object[]{item, locale});
            }
        }
        return rows;
    }

    static final String PREFIX = "wechat:bind:result:v1:";
    private static final String REDIRECT = "https://profile.invalid/user/profile?wxBindMsgId=";
    private static final Long OWNER = 70103L;
    private static final Long OTHER = 90301L;
    private static final String SOCIAL_ERROR = "controlled social error";
    private final Case scenario;
    private final String language;
    private final String callbackLanguage;
    private final ObjectMapper json = new ObjectMapper();
    private final RedisCache cache = mock(RedisCache.class);
    private final ISocialUserService users = mock(ISocialUserService.class);
    private final SocialLoginServiceImpl login = new SocialLoginServiceImpl();
    private final ServiceException failure = new ServiceException("controlled cache error");
    private final Map<String, Object> entries = new HashMap<>();
    private final List<String> reads = new ArrayList<>();
    private final String requestId = random();
    private final String ticket = random();
    private final String open = random();
    private final String union = random();
    private final String access = random();
    private String savedKey;
    private Object savedValue;
    private int lifetime;
    private int seconds;
    private int writes;
    private int cacheWrites;
    private int exchanges;
    private boolean redirected;
    private boolean validWrite = true;

    public R45WeChatResultTest(Case scenario, String language) {
        this.scenario = scenario;
        this.language = language;
        this.callbackLanguage = "en-US".equals(language) ? null : "en-US";
    }

    private static String random() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    static MockMvc authenticated(WeChatController controller, Long account, String sessionLanguage,
                                 boolean password, Object... others) {
        var tokens = mock(TokenService.class);
        if (account != null) {
            LoginUser user = new LoginUser(account, 7L, sessionLanguage, new SysUser(account), Set.of());
            user.setNeedChangePwd(password);
            when(tokens.getLoginUser(any())).thenReturn(user);
        }
        List<Object> endpoints = new ArrayList<>(List.of(others));
        endpoints.add(controller);
        return MockMvcBuilders.standaloneSetup(endpoints.toArray())
                .addFilters(new SessionAuthenticationFilter(tokens, PermitAllUrlProperties::new))
                .setLocaleResolver(new I18nConfig().localeResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    static JsonNode readResult(WeChatController controller, Long account, String id, String language) throws Exception {
        var request = get("/wechat/getWxBindMsg").param("wxBindMsgId", id);
        if (language != null) request.header(Constants.LANGUAGE, language);
        var response = authenticated(controller, account, null, false).perform(request.accept(MediaType.APPLICATION_JSON)).andReturn().getResponse();
        assertEquals(200, response.getStatus());
        return new ObjectMapper().readTree(response.getContentAsByteArray());
    }

    private WeChatController prepare() {
        var platforms = mock(ISocialPlatformService.class);
        var platform = new SocialPlatform();
        platform.setRedirectLoginUri(REDIRECT);
        when(platforms.selectSocialPlatformByPlatform(any())).thenReturn(scenario == Case.UNCONFIGURED ? null : platform);
        when(cache.getCacheObject(anyString())).thenAnswer(call -> {
            String key = call.getArgument(0);
            if (key.equals(WX_BIND_REDIS_KEY + requestId)) {
                return scenario == Case.REQUEST_EXPIRED ? null : OWNER;
            }
            reads.add(key);
            if (scenario == Case.READ_ERROR) throw failure;
            if (key.equals(savedKey) && seconds >= lifetime) return null;
            return entries.get(key);
        });
        doAnswer(call -> {
            cacheWrites++;
            savedKey = call.getArgument(0);
            savedValue = call.getArgument(1);
            lifetime = call.getArgument(2);
            assertSame(TimeUnit.SECONDS, call.getArgument(3));
            if (scenario == Case.WRITE_ERROR) throw failure;
            entries.put(savedKey, savedValue);
            return null;
        }).when(cache).setCacheObject(anyString(), any(), anyInt(), any(TimeUnit.class));
        when(users.selectBySysUserId(OWNER)).thenReturn(scenario == Case.ALREADY || scenario == Case.CROSS_REJECTED
                ? List.of(new SocialUser()) : List.of());
        when(users.selectSysUserIdByUnionId(union)).thenReturn(scenario == Case.CONFLICT ? OTHER : null);
        when(users.insertSocialUser(any())).thenAnswer(call -> {
            writes++;
            SocialUser value = call.getArgument(0);
            validWrite &= OWNER.equals(value.getSysUserId()) && open.equals(value.getOpenId()) && union.equals(value.getUnionId());
            return scenario == Case.ZERO || scenario == Case.CROSS_ZERO ? 0 : 1;
        });
        setField(login, "redisCache", cache);
        var service = new WeChatServiceImpl();
        setField(service, "socialPlatformService", platforms);
        setField(service, "redisCache", cache);
        setField(service, "socialUserService", users);
        setField(service, "socialLoginService", login);
        var controller = new WeChatController();
        setField(controller, "weChatService", service);
        return controller;
    }

    private String callback(WeChatController controller) throws Exception {
        var request = get("/wechat/wxBind/callback").param("wxBindId", requestId)
                .param("code", scenario == Case.CANCEL ? "" : ticket).param("state", random());
        if (callbackLanguage != null) request.header(Constants.LANGUAGE, callbackLanguage);
        var result = authenticated(controller, null, null, false).perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
        if (scenario == Case.WRITE_ERROR) {
            assertSame(failure, result.getResolvedException());
            assertNull(result.getResponse().getRedirectedUrl());
            return null;
        }
        assertNull(result.getResolvedException());
        assertEquals(302, result.getResponse().getStatus());
        String address = result.getResponse().getRedirectedUrl();
        String base = scenario == Case.UNCONFIGURED ? "https://localhost/user/profile?wxBindMsgId=" : REDIRECT;
        assertTrue(address != null && address.startsWith(base));
        String id = address.substring(base.length());
        assertTrue(id.matches("[a-fA-F0-9]{32}") && !id.equals(requestId) && !id.equals(ticket));
        assertTrue(savedKey != null && savedKey.endsWith(id));
        assertEquals(60, lifetime);
        redirected = true;
        return id;
    }

    private boolean usesCallback() {
        return switch (scenario) {
            case MISSING, EMPTY, OMITTED, BAD_TYPE, BAD_STATE, NO_OWNER, WRONG_OWNER, EXTRA_FIELDS,
                    GENERIC_WITH_OWNER, OLD_SUCCESS, OLD_ERROR, SOCIAL_ID, SOCIAL_PRESENT, SOCIAL_EMPTY -> false;
            default -> true;
        };
    }

    private boolean socialQuery() {
        return scenario == Case.SOCIAL_PRESENT || scenario == Case.SOCIAL_EMPTY || scenario == Case.SOCIAL_BIND_ID;
    }

    private String issue(WeChatController controller) throws Exception {
        if (usesCallback()) return callback(controller);
        if (scenario == Case.SOCIAL_ID || scenario == Case.SOCIAL_PRESENT) return login.genErrorId(SOCIAL_ERROR);
        var id = random();
        switch (scenario) {
            case OLD_SUCCESS -> entries.put(LOGIN_ERROR_MSG_REDIS_KEY + id, "绑定成功");
            case OLD_ERROR -> entries.put(LOGIN_ERROR_MSG_REDIS_KEY + id, "旧提示");
            case BAD_TYPE -> entries.put(PREFIX + id, Map.of("message", "绑定成功"));
            case BAD_STATE -> entries.put(PREFIX + id, "绑定成功");
            case NO_OWNER -> entries.put(PREFIX + id, "SUCCESS");
            case WRONG_OWNER -> entries.put(PREFIX + id, "SUCCESS:0" + OWNER);
            case EXTRA_FIELDS -> entries.put(PREFIX + id, "SUCCESS:" + OWNER + ":extra");
            case GENERIC_WITH_OWNER -> entries.put(PREFIX + id, "CANCEL:" + OWNER);
            case EMPTY -> { return ""; }
            default -> { }
        }
        return id;
    }

    private MvcResult query(WeChatController controller, String id, String locale) throws Exception {
        var original = new SocialLoginController();
        setField(original, "iSocialLoginService", login);
        Long account = switch (scenario) {
            case CROSS_ACCOUNT, CROSS_REJECTED, CROSS_ZERO -> OTHER;
            case ANONYMOUS, SOCIAL_PRESENT, SOCIAL_EMPTY, SOCIAL_BIND_ID -> null;
            default -> OWNER;
        };
        var mvc = authenticated(controller, account, scenario == Case.SESSION_LANGUAGE ? "en-US" : null,
                scenario == Case.PASSWORD, original);
        var request = socialQuery() ? get("/auth/getErrorMsg/{id}", id) : get("/wechat/getWxBindMsg");
        if (!socialQuery() && scenario != Case.OMITTED) request.param("wxBindMsgId", id);
        if (locale != null) request.header(Constants.LANGUAGE, locale);
        return mvc.perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
    }

    private int expectedCode() {
        return switch (scenario) {
            case SUCCESS, STILL_VALID, REPEAT, SESSION_LANGUAGE -> 200;
            case PASSWORD -> 403;
            case ANONYMOUS -> 401;
            case SOCIAL_EMPTY, SOCIAL_BIND_ID -> 502;
            default -> 500;
        };
    }

    private String expectedMessage(boolean en) {
        return switch (scenario) {
            case SUCCESS, STILL_VALID, REPEAT, SESSION_LANGUAGE -> en ? "Binding successful" : "绑定成功";
            case ZERO -> en ? "Binding failed" : "绑定失败";
            case REQUEST_EXPIRED -> en ? "The QR code has expired, please click bind again" : "二维码已失效，请重新点击绑定";
            case UNCONFIGURED -> en ? "Please first configure the WeChat Open Platform website application personal center binding information"
                    : "请先配置微信开放平台网站应用个人中心绑定信息";
            case CANCEL -> en ? "You have cancelled authorization or have not obtained authorization information"
                    : "您已取消授权或未获取到授权信息";
            case ALREADY -> en ? "Your account has been linked to WeChat, please unbind it first" : "您的账号已绑定微信，请先解绑";
            case CONFLICT -> en ? "Your WeChat account has already been linked to another account. Please log in and unbind it using WeChat first, and then try again"
                    : "您的微信已绑定其他账号，请先使用微信登录解绑后重试";
            case INFO_ERROR -> en ? "Failed to obtain WeChat information, please try again!" : "获取微信信息失败，请重试！";
            case ANONYMOUS -> en ? "Please log in and try again" : "请登录后重试";
            case PASSWORD -> en ? "Change the factory default password first." : "请先修改出厂默认密码";
            case EMPTY, OMITTED -> en ? "Please pass in the binding information ID" : "请传入绑定信息ID";
            case SOCIAL_PRESENT -> SOCIAL_ERROR;
            case SOCIAL_EMPTY, SOCIAL_BIND_ID -> "";
            case READ_ERROR, WRITE_ERROR -> failure.getMessage();
            default -> en ? "We couldn't confirm the WeChat binding result. Check the current binding status in your profile."
                    : "无法确认微信绑定结果，请在个人中心查看当前绑定状态。";
        };
    }

    private boolean storageMatches(String id) {
        if (!usesCallback()) return true;
        if (cacheWrites != 1 || !(savedValue instanceof String text) || lifetime != 60
                || !savedKey.startsWith(PREFIX) || (id != null && !savedKey.equals(PREFIX + id))) return false;
        String expected = switch (scenario) {
            case UNCONFIGURED -> "UNCONFIGURED";
            case CANCEL -> "CANCEL";
            case REQUEST_EXPIRED -> "EXPIRED";
            case ALREADY, CROSS_REJECTED -> "ALREADY:" + OWNER;
            case CONFLICT -> "CONFLICT:" + OWNER;
            case INFO_ERROR -> "INFO_ERROR:" + OWNER;
            case ZERO, CROSS_ZERO -> "FAILED:" + OWNER;
            default -> "SUCCESS:" + OWNER;
        };
        return expected.equals(text);
    }

    private void exercise(WeChatController controller) throws Exception {
        String id = issue(controller);
        int before = writes, beforeCache = cacheWrites, beforeHttp = exchanges;
        int expectedWrites = switch (scenario) {
            case UNCONFIGURED, CANCEL, REQUEST_EXPIRED, ALREADY, CROSS_REJECTED, CONFLICT, INFO_ERROR -> 0;
            default -> usesCallback() ? 1 : 0;
        };
        assertEquals(expectedWrites, before);
        assertTrue(validWrite);
        assertEquals(usesCallback() && scenario != Case.WRITE_ERROR, redirected);
        seconds = scenario == Case.RESULT_EXPIRED ? 60 : scenario == Case.STILL_VALID ? 59 : 0;
        clearInvocations(users, cache);
        boolean stored = storageMatches(id);
        var report = new LinkedHashMap<String, Object>();
        report.put("case", scenario);
        report.put("language", language);
        report.put("callbackLanguage", usesCallback() ? callbackLanguage : null);
        report.put("redirected", redirected);
        report.put("callbackWrites", writes);
        report.put("ttl", lifetime);
        report.put("age", seconds);
        report.put("storageMatches", stored);
        boolean matches = true;
        if (scenario != Case.WRITE_ERROR) {
            var result = query(controller, id, language);
            JsonNode body = json.readTree(result.getResponse().getContentAsByteArray());
            boolean en = "en-US".equals(language) || (language == null && scenario == Case.SESSION_LANGUAGE);
            boolean expectedError = scenario == Case.READ_ERROR;
            boolean typed = body.path("code").isInt() && body.path("msg").isTextual();
            boolean message = typed && expectedMessage(en).equals(body.path("msg").textValue());
            int http = result.getResponse().getStatus();
            boolean shape = scenario == Case.PASSWORD ? body.size() == 3 && body.path("needChangePwd").asBoolean()
                    : body.size() == 2;
            boolean correct = http == (scenario == Case.PASSWORD ? 403 : 200) && typed
                    && body.path("code").intValue() == expectedCode() && message && shape
                    && result.getResolvedException() == (expectedError ? failure : null);
            report.put("http", http);
            report.put("code", body.path("code").asInt());
            report.put("typed", typed);
            report.put("expectedMessage", message);
            String text = body.path("msg").asText();
            report.put("observed", "操作成功".equals(text) ? "DEFAULT_SUCCESS"
                    : "绑定成功".equals(text) ? "ZH_SUCCESS"
                    : "绑定失败".equals(text) ? "ZH_FAILURE"
                    : expectedMessage(true).equals(text) ? "EXPECTED_EN"
                    : expectedMessage(false).equals(text) ? "EXPECTED_ZH"
                    : SOCIAL_ERROR.equals(text) ? "SOCIAL_TEXT" : "OTHER");
            report.put("responseMatches", correct);
            // 只允许回放已比对成功且仅含 code、msg 的公开提示。
            if (correct && !socialQuery() && !expectedError && http == 200 && expectedCode() != 401) {
                report.put("receipt", body);
            }
            matches = correct;
            if (scenario == Case.REPEAT) {
                String alternate = en ? "zh-CN" : "en-US";
                JsonNode again = json.readTree(query(controller, id, alternate).getResponse().getContentAsByteArray());
                matches &= again.path("code").intValue() == 200 && expectedMessage(!en).equals(again.path("msg").textValue());
            }
        }
        boolean noRead = switch (scenario) {
            case EMPTY, OMITTED, ANONYMOUS, PASSWORD, WRITE_ERROR -> true;
            default -> false;
        };
        String key = (socialQuery() ? LOGIN_ERROR_MSG_REDIS_KEY : PREFIX) + id;
        int count = noRead ? 0 : scenario == Case.REPEAT ? 2 : 1;
        boolean lookedUp = reads.size() == count && reads.stream().allMatch(key::equals);
        report.put("reads", reads.size());
        report.put("lookupMatches", lookedUp);
        report.put("queryWrites", writes - before + cacheWrites - beforeCache);
        System.out.println("R45-RESULT " + json.writeValueAsString(report));
        assertTrue("查询返回码、提示、字段和异常", matches);
        assertTrue("查询缓存来源和次数", lookedUp);
        assertTrue("回调存储内容和归属", stored);
        assertEquals(beforeHttp, exchanges);
        verifyNoInteractions(users);
        verify(cache, times(count)).getCacheObject(anyString());
        verifyNoMoreInteractions(cache);
    }

    @Test
    public void result() throws Exception {
        try (var messages = new TestMessages();
             var http = mockStatic(HttpUtils.class, call -> {
                 assertEquals("sendGet", call.getMethod().getName());
                 exchanges++;
                 if (scenario == Case.INFO_ERROR) return "{}";
                 return json.writeValueAsString(Map.of("access_token", access, "openid", open, "unionid", union));
             })) {
            exercise(prepare());
        }
    }
}
