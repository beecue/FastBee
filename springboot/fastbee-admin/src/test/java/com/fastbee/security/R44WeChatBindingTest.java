package com.fastbee.security;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.enums.SocialPlatformType;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.http.HttpUtils;
import com.fastbee.data.controller.wechat.WeChatController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.SocialPlatform;
import com.fastbee.iot.domain.SocialUser;
import com.fastbee.iot.mapper.SocialUserMapper;
import com.fastbee.iot.service.ISocialPlatformService;
import com.fastbee.iot.service.impl.SocialLoginServiceImpl;
import com.fastbee.iot.service.impl.SocialUserServiceImpl;
import com.fastbee.iot.wechat.impl.WeChatServiceImpl;
import com.fastbee.system.service.ISysUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.mockito.invocation.InvocationOnMock;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.fastbee.iot.service.impl.SocialLoginServiceImpl.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 在 HTTP、缓存和 Mapper 边界使用合成数据。回执、票据和身份只在内存比较。 */
@RunWith(Parameterized.class)
public class R44WeChatBindingTest {
    enum Case {
        INFO_OPEN_MISMATCH, INFO_UNION_MISMATCH, INFO_NULL, INFO_BLANK, INFO_MALFORMED, INFO_ARRAY,
        INFO_REJECTED, INFO_NULL_CODE, INFO_BOOLEAN_CODE, INFO_EMPTY_CODE, INFO_OPEN_MISSING,
        INFO_OPEN_NULL, INFO_OPEN_BLANK, INFO_OPEN_TYPE, INFO_OPEN_PADDED, INFO_UNION_NULL,
        INFO_UNION_EMPTY, INFO_UNION_BLANK, INFO_UNION_TYPE, INFO_UNION_PADDED, INFO_NICK_TYPE, INFO_AVATAR_TYPE,
        AUTH_NULL, AUTH_BLANK, AUTH_MALFORMED, AUTH_ARRAY, AUTH_REJECTED, AUTH_BOOLEAN_CODE,
        AUTH_NULL_CODE, AUTH_EMPTY_CODE, AUTH_FRACTION, AUTH_TOKEN_MISSING, AUTH_TOKEN_BLANK,
        AUTH_TOKEN_NULL, AUTH_TOKEN_TYPE, AUTH_OPEN_MISSING, AUTH_OPEN_BLANK, AUTH_OPEN_TYPE,
        AUTH_UNION_MISSING, AUTH_UNION_NULL, AUTH_UNION_BLANK, AUTH_UNION_TYPE, AUTH_REFRESH_TYPE,
        UNCONFIGURED, CANCELLED, EXPIRED, ALREADY_BOUND, UNION_CONFLICT, ROW_CONFLICT,
        ROW_CONFLICT_SAME_UNION_OWNER, ROW_OPEN_MISMATCH, ROW_UNION_MISMATCH, ROW_UNION_NULL,
        CACHE_ERROR, ACCOUNT_QUERY_ERROR, UNION_QUERY_ERROR, ROW_QUERY_ERROR, INSERT_ERROR, UPDATE_ERROR,
        MESSAGE_ERROR, INSERT, UPDATE, OWN_UPDATE, NO_UNION, NEW_NO_UNION, ZERO_CODE, TEXT_ZERO_CODE,
        INSERT_ZERO, UPDATE_ZERO, UPDATE_NO_CREATOR, MOBILE
    }

    private static final EnumSet<Case> AUTH_ERRORS = EnumSet.range(Case.AUTH_NULL, Case.AUTH_REFRESH_TYPE);
    private static final EnumSet<Case> INFO_ERRORS = EnumSet.range(Case.INFO_OPEN_MISMATCH, Case.INFO_AVATAR_TYPE);
    private static final EnumSet<Case> ROW_ERRORS = EnumSet.range(Case.ROW_CONFLICT, Case.ROW_UNION_NULL);
    private static final EnumSet<Case> BUSINESS_ERRORS = EnumSet.range(Case.CACHE_ERROR, Case.MESSAGE_ERROR);
    private static final EnumSet<Case> NEW = EnumSet.of(Case.INSERT, Case.NEW_NO_UNION, Case.INSERT_ZERO,
            Case.INSERT_ERROR, Case.MOBILE);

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

    private static final Long ACCOUNT = 301L;
    private static final Long OTHER = 702L;
    private static final Long ROW = 903L;
    private static final String REDIRECT = "https://profile.invalid/user/profile?wxBindMsgId=";
    private final Case scenario;
    private final String language;
    private final String code = random();
    private final String state = random();
    private final String requestId = random();
    private final String access = random();
    private final String refresh = random();
    private final String open = "A" + random();
    private final String union = "B" + random();
    private final String nick = random();
    private final String avatar = random();
    private final String session = random();
    private final String app = random();
    private final String secret = random();
    private final ObjectMapper json = new ObjectMapper();
    private final List<String> calls = new ArrayList<>();
    private final SocialUserMapper mapper = mock(SocialUserMapper.class);
    private final RedisCache cache = mock(RedisCache.class);
    private final ServiceException failure = new ServiceException("controlled dependency failure");
    private final SocialUser target = new SocialUser();
    private final Date created = new Date(1234);
    private SocialUser written;
    private String storedResult;
    private int resultReads;
    private String messageId;
    private boolean queryMatches = true;
    private boolean requestMatches = true;

    public R44WeChatBindingTest(Case scenario, String language) {
        this.scenario = scenario;
        this.language = language;
    }

    private static String random() {
        return UUID.randomUUID().toString();
    }

    private String authorization() throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("openid", open);
        data.put("unionid", union);
        data.put("access_token", access);
        data.put("refresh_token", refresh);
        data.put("expires_in", 123);
        switch (scenario) {
            case AUTH_NULL -> { return null; }
            case AUTH_BLANK -> { return " \t\n"; }
            case AUTH_MALFORMED -> { return "{" + access; }
            case AUTH_ARRAY -> { return json.writeValueAsString(List.of(data)); }
            case AUTH_REJECTED -> data.put("errcode", 1);
            case AUTH_BOOLEAN_CODE -> data.put("errcode", false);
            case AUTH_NULL_CODE -> data.put("errcode", null);
            case AUTH_EMPTY_CODE -> data.put("errcode", "");
            case AUTH_FRACTION -> data.put("errcode", 0.5);
            case AUTH_TOKEN_MISSING -> data.remove("access_token");
            case AUTH_TOKEN_BLANK -> data.put("access_token", " \t");
            case AUTH_TOKEN_NULL -> data.put("access_token", null);
            case AUTH_TOKEN_TYPE -> data.put("access_token", Map.of("value", access));
            case AUTH_OPEN_MISSING -> data.remove("openid");
            case AUTH_OPEN_BLANK -> data.put("openid", "\t ");
            case AUTH_OPEN_TYPE -> data.put("openid", 12);
            case AUTH_UNION_MISSING -> data.remove("unionid");
            case AUTH_UNION_NULL -> data.put("unionid", null);
            case AUTH_UNION_BLANK -> data.put("unionid", "  ");
            case AUTH_UNION_TYPE -> data.put("unionid", List.of(union));
            case AUTH_REFRESH_TYPE -> data.put("refresh_token", 15);
            case ZERO_CODE -> data.put("errcode", 0);
            case TEXT_ZERO_CODE -> data.put("errcode", "0");
            default -> { }
        }
        return json.writeValueAsString(data);
    }

    private String userInfo() throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("openid", open);
        data.put("unionid", union);
        data.put("nickname", nick);
        data.put("headimgurl", avatar);
        data.put("sex", 1);
        switch (scenario) {
            case INFO_NULL -> { return null; }
            case INFO_BLANK -> { return " \n"; }
            case INFO_MALFORMED -> { return "{" + open; }
            case INFO_ARRAY -> { return json.writeValueAsString(List.of(data)); }
            case INFO_REJECTED -> data.put("errcode", "1");
            case INFO_NULL_CODE -> data.put("errcode", null);
            case INFO_BOOLEAN_CODE -> data.put("errcode", false);
            case INFO_EMPTY_CODE -> data.put("errcode", "");
            case INFO_OPEN_MISSING -> data.remove("openid");
            case INFO_OPEN_NULL -> data.put("openid", null);
            case INFO_OPEN_BLANK -> data.put("openid", " ");
            case INFO_OPEN_TYPE -> data.put("openid", List.of(open));
            case INFO_OPEN_MISMATCH -> data.put("openid", "a" + open.substring(1));
            case INFO_OPEN_PADDED -> data.put("openid", " " + open);
            case INFO_UNION_MISMATCH -> data.put("unionid", "b" + union.substring(1));
            case INFO_UNION_NULL -> data.put("unionid", null);
            case INFO_UNION_EMPTY -> data.put("unionid", "");
            case INFO_UNION_BLANK -> data.put("unionid", " \t");
            case INFO_UNION_TYPE -> data.put("unionid", Map.of("value", union));
            case INFO_UNION_PADDED -> data.put("unionid", union + " ");
            case INFO_NICK_TYPE -> data.put("nickname", Map.of("value", nick));
            case INFO_AVATAR_TYPE -> data.put("headimgurl", List.of(avatar));
            case NO_UNION, NEW_NO_UNION -> data.remove("unionid");
            case ZERO_CODE -> data.put("errcode", 0);
            case TEXT_ZERO_CODE -> data.put("errcode", "0");
            default -> { }
        }
        return json.writeValueAsString(data);
    }

    private Object exchange(InvocationOnMock call) throws Exception {
        if (!"sendGet".equals(call.getMethod().getName()) || call.getArguments().length != 1) {
            throw new AssertionError("出现未约定的外部调用");
        }
        String url = call.getArgument(0);
        if (!calls.contains("authorization")) {
            calls.add("authorization");
            requestMatches &= url.endsWith("/sns/oauth2/access_token?appid=" + app + "&secret=" + secret
                    + "&code=" + code + "&grant_type=authorization_code");
            return authorization();
        }
        calls.add("info");
        requestMatches &= url.endsWith("/sns/userinfo?access_token=" + access + "&openid=" + open);
        return userInfo();
    }

    private void prepareCache() {
        when(cache.getCacheObject(anyString())).thenAnswer(call -> {
            if (messageId != null && (R45WeChatResultTest.PREFIX + messageId).equals(call.getArgument(0))) {
                resultReads++;
                return storedResult;
            }
            calls.add("cache");
            requestMatches &= (WX_BIND_REDIS_KEY + requestId).equals(call.getArgument(0));
            if (scenario == Case.CACHE_ERROR) throw failure;
            return scenario == Case.EXPIRED ? null : ACCOUNT;
        });
        doAnswer(call -> {
            calls.add("message");
            if (scenario == Case.MESSAGE_ERROR) throw failure;
            String key = call.getArgument(0);
            assertTrue(key.startsWith(R45WeChatResultTest.PREFIX));
            messageId = key.substring(R45WeChatResultTest.PREFIX.length());
            assertFalse(messageId.isBlank());
            storedResult = call.getArgument(1);
            assertTrue(clean(storedResult));
            assertTrue(Integer.valueOf(60).equals(call.getArgument(2)) && call.getArgument(3) == TimeUnit.SECONDS);
            return null;
        }).when(cache).setCacheObject(anyString(), any(), anyInt(), any(TimeUnit.class));
    }

    private void prepareData() {
        target.setSocialUserId(ROW).setOpenId(open).setUnionId(union).setStatus("0").setUuid(random())
                .setNickname(random()).setSource("old").setGender(2).setExpireIn(91L).setDelFlag("0");
        if (scenario != Case.UPDATE_NO_CREATOR) {
            target.setCreateBy("original");
            target.setCreateTime(created);
        }
        switch (scenario) {
            case ROW_CONFLICT, ROW_CONFLICT_SAME_UNION_OWNER -> target.setSysUserId(OTHER);
            case ROW_OPEN_MISMATCH -> target.setOpenId(open + " ");
            case ROW_UNION_MISMATCH -> target.setUnionId("b" + union.substring(1));
            case ROW_UNION_NULL -> target.setUnionId(null);
            case OWN_UPDATE -> target.setSysUserId(ACCOUNT);
            default -> { }
        }
        when(mapper.selectBySysUserId(any())).thenAnswer(call -> {
            calls.add("account");
            queryMatches &= ACCOUNT.equals(call.getArgument(0));
            if (scenario == Case.ACCOUNT_QUERY_ERROR) throw failure;
            return scenario == Case.ALREADY_BOUND ? List.of(new SocialUser()) : List.of();
        });
        when(mapper.selectSysUserIdByUnionId(any())).thenAnswer(call -> {
            calls.add("owner");
            queryMatches &= union.equals(call.getArgument(0));
            return switch (scenario) {
                case UNION_QUERY_ERROR -> throw failure;
                case UNION_CONFLICT -> OTHER;
                case ROW_CONFLICT_SAME_UNION_OWNER, OWN_UPDATE, MOBILE -> ACCOUNT;
                default -> null;
            };
        });
        when(mapper.selectOneByOpenIdAndUnionId(any(), any())).thenAnswer(call -> {
            calls.add("target");
            queryMatches &= open.equals(call.getArgument(0)) && union.equals(call.getArgument(1));
            if (scenario == Case.ROW_QUERY_ERROR) throw failure;
            return NEW.contains(scenario) ? null : target;
        });
        when(mapper.insertSocialUser(any())).thenAnswer(call -> write(call.getArgument(0), "insert"));
        when(mapper.updateSocialUser(any())).thenAnswer(call -> write(call.getArgument(0), "update"));
    }

    private int write(SocialUser user, String operation) {
        calls.add(operation);
        written = user;
        if (scenario == Case.INSERT_ERROR || scenario == Case.UPDATE_ERROR) throw failure;
        return scenario == Case.INSERT_ZERO || scenario == Case.UPDATE_ZERO ? 0 : 1;
    }

    private WeChatController controller() {
        var platforms = mock(ISocialPlatformService.class);
        var platform = new SocialPlatform();
        String type = (scenario == Case.MOBILE ? SocialPlatformType.WECHAT_OPEN_MOBILE
                : SocialPlatformType.WECHAT_OPEN_WEB_BIND).getSourceClient();
        platform.setPlatform(type);
        platform.setClientId(app);
        platform.setSecretKey(secret);
        platform.setRedirectLoginUri(REDIRECT);
        when(platforms.selectSocialPlatformByPlatform(any())).thenAnswer(call -> {
            calls.add("platform");
            requestMatches &= type.equals(call.getArgument(0));
            return scenario == Case.UNCONFIGURED ? null : platform;
        });
        var social = new SocialUserServiceImpl();
        setField(social, "socialUserMapper", mapper);
        var messages = new SocialLoginServiceImpl();
        setField(messages, "redisCache", cache);
        var service = new WeChatServiceImpl();
        setField(service, "socialPlatformService", platforms);
        setField(service, "redisCache", cache);
        setField(service, "socialUserService", social);
        setField(service, "socialLoginService", messages);
        if (scenario == Case.MOBILE) {
            var users = mock(ISysUserService.class);
            var login = mock(SysLoginService.class);
            var account = new SysUser();
            account.setUserName(random());
            account.setPassword(random());
            when(users.selectUserById(any())).thenAnswer(call -> {
                calls.add("user");
                queryMatches &= ACCOUNT.equals(call.getArgument(0));
                return account;
            });
            when(login.redirectLogin(any(), any(), any())).thenAnswer(call -> {
                calls.add("login");
                requestMatches &= account.getUserName().equals(call.getArgument(0))
                        && account.getPassword().equals(call.getArgument(1)) && Objects.equals(language, call.getArgument(2));
                return session;
            });
            setField(service, "sysUserService", users);
            setField(service, "sysLoginService", login);
        }
        var controller = new WeChatController();
        setField(controller, "weChatService", service);
        return controller;
    }

    private MvcResult submit() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller())
                .addFilters(new SessionAuthenticationFilter(mock(TokenService.class), PermitAllUrlProperties::new))
                .setLocaleResolver(new I18nConfig().localeResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var request = scenario == Case.MOBILE
                ? post("/wechat/mobileLogin").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("code", code)))
                : get("/wechat/wxBind/callback").param("code", scenario == Case.CANCELLED ? "" : code)
                    .param("state", state).param("wxBindId", requestId);
        if (language != null) request.header(Constants.LANGUAGE, language);
        return mvc.perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
    }

    private List<String> expectedCalls() {
        if (scenario == Case.MOBILE) {
            return List.of("platform", "authorization", "target", "owner", "info", "insert", "user", "login");
        }
        List<String> expected = new ArrayList<>();
        expected.add("platform");
        if (scenario == Case.UNCONFIGURED || scenario == Case.CANCELLED) return message(expected);
        expected.add("cache");
        if (scenario == Case.CACHE_ERROR) return expected;
        if (scenario == Case.EXPIRED) return message(expected);
        expected.add("account");
        if (scenario == Case.ACCOUNT_QUERY_ERROR) return expected;
        if (scenario == Case.ALREADY_BOUND) return message(expected);
        expected.add("authorization");
        if (AUTH_ERRORS.contains(scenario)) return message(expected);
        expected.add("owner");
        if (scenario == Case.UNION_QUERY_ERROR) return expected;
        if (scenario == Case.UNION_CONFLICT) return message(expected);
        expected.add("target");
        if (scenario == Case.ROW_QUERY_ERROR) return expected;
        if (ROW_ERRORS.contains(scenario)) return message(expected);
        expected.add("info");
        if (!INFO_ERRORS.contains(scenario)) expected.add(NEW.contains(scenario) ? "insert" : "update");
        if (scenario == Case.INSERT_ERROR || scenario == Case.UPDATE_ERROR) return expected;
        return message(expected);
    }

    private List<String> message(List<String> expected) {
        expected.add("message");
        return expected;
    }

    private String expectedMessage() {
        boolean en = "en-US".equals(language);
        if (BUSINESS_ERRORS.contains(scenario) || scenario == Case.MOBILE) return null;
        return switch (scenario) {
            case UNCONFIGURED -> en ? "Please first configure the WeChat Open Platform website application personal center binding information"
                    : "请先配置微信开放平台网站应用个人中心绑定信息";
            case CANCELLED -> en ? "You have cancelled authorization or have not obtained authorization information"
                    : "您已取消授权或未获取到授权信息";
            case EXPIRED -> en ? "The QR code has expired, please click bind again" : "二维码已失效，请重新点击绑定";
            case ALREADY_BOUND -> en ? "Your account has been linked to WeChat, please unbind it first" : "您的账号已绑定微信，请先解绑";
            case UNION_CONFLICT, ROW_CONFLICT, ROW_CONFLICT_SAME_UNION_OWNER -> en ?
                    "Your WeChat account has already been linked to another account. Please log in and unbind it using WeChat first, and then try again"
                    : "您的微信已绑定其他账号，请先使用微信登录解绑后重试";
            case INSERT_ZERO, UPDATE_ZERO -> en ? "Binding failed" : "绑定失败";
            default -> {
                if (AUTH_ERRORS.contains(scenario) || INFO_ERRORS.contains(scenario) || ROW_ERRORS.contains(scenario)) {
                    yield en ? "Failed to obtain WeChat information, please try again!" : "获取微信信息失败，请重试！";
                }
                yield en ? "Binding successful" : "绑定成功";
            }
        };
    }

    private boolean writeMatches() {
        if (written == null) return false;
        if (!ACCOUNT.equals(written.getSysUserId()) || !open.equals(written.getOpenId())
                || !union.equals(written.getUnionId()) || !access.equals(written.getAccessToken())
                || !refresh.equals(written.getRefreshToken()) || !"1".equals(written.getStatus())
                || !nick.equals(written.getNickname()) || !nick.equals(written.getUsername())
                || !avatar.equals(written.getAvatar()) || written.getUuid() == null || written.getUuid().isBlank()) {
            return false;
        }
        boolean insert = NEW.contains(scenario);
        if (!Objects.equals(insert ? null : ROW, written.getSocialUserId())) return false;
        if (insert || scenario == Case.UPDATE_NO_CREATOR) {
            if (!"System".equals(written.getCreateBy()) || written.getCreateTime() == null) return false;
        } else if (!"original".equals(written.getCreateBy()) || !created.equals(written.getCreateTime())) {
            return false;
        }
        if (scenario == Case.MOBILE) {
            String source = SocialPlatformType.WECHAT_OPEN_MOBILE.getSourceClient();
            return source.equals(written.getSourceClient()) && source.toUpperCase(java.util.Locale.ROOT).equals(written.getSource())
                    && code.equals(written.getCode()) && Integer.valueOf(1).equals(written.getGender())
                    && Long.valueOf(123).equals(written.getExpireIn());
        }
        String source = SocialPlatformType.WECHAT_OPEN_WEB.getSourceClient();
        return source.equals(written.getSource()) && source.equals(written.getSourceClient())
                && "System".equals(written.getUpdateBy()) && written.getUpdateTime() != null
                && (insert || (Integer.valueOf(2).equals(written.getGender()) && "0".equals(written.getDelFlag())
                && Long.valueOf(91).equals(written.getExpireIn())));
    }

    private boolean clean(String value) {
        if (value == null) return true;
        return List.of(code, state, requestId, access, refresh, open, union, nick, avatar, app, secret)
                .stream().noneMatch(value::contains);
    }

    private boolean cleanEvent(ILoggingEvent event) {
        return clean(event.getMessage()) && clean(Arrays.deepToString(event.getArgumentArray()))
                && clean(event.getFormattedMessage())
                && (event.getThrowableProxy() == null || clean(ThrowableProxyUtil.asString(event.getThrowableProxy())));
    }

    private void check(MvcResult result, String before, List<ILoggingEvent> logs) throws Exception {
        var response = result.getResponse();
        var error = result.getResolvedException();
        String redirect = response.getRedirectedUrl();
        String destination = scenario == Case.UNCONFIGURED ? "https://localhost/user/profile?wxBindMsgId=" : REDIRECT;
        boolean redirected = messageId != null && (destination + messageId).equals(redirect);
        boolean unchanged = before.equals(json.writeValueAsString(target));
        String storedMessage = null;
        if (redirected) {
            var reply = R45WeChatResultTest.readResult(controller(), ACCOUNT, messageId, language);
            assertEquals(1, resultReads);
            assertTrue(reply.path("code").isInt() && reply.path("msg").isTextual());
            boolean success = written != null && scenario != Case.INSERT_ZERO && scenario != Case.UPDATE_ZERO;
            assertEquals(success ? 200 : 500, reply.get("code").intValue());
            storedMessage = reply.get("msg").textValue();
        }
        boolean messageMatches = Objects.equals(expectedMessage(), storedMessage);
        boolean mobile = scenario == Case.MOBILE;
        boolean business = BUSINESS_ERRORS.contains(scenario);
        boolean safe = clean(redirect) && clean(storedMessage) && clean(response.getContentAsString())
                && logs.stream().allMatch(this::cleanEvent) && (error == null || error == failure);
        List<String> expected = expectedCalls();
        boolean shouldWrite = expected.contains("insert") || expected.contains("update");
        // 脱敏报告不含缓存键、消息标识、外部响应、请求和身份字段原值。
        var report = new LinkedHashMap<String, Object>();
        report.put("case", scenario);
        report.put("language", language);
        report.put("calls", calls);
        report.put("http", response.getStatus());
        report.put("redirectMatches", redirected);
        report.put("messageMatches", messageMatches);
        report.put("requestMatches", requestMatches);
        report.put("queryMatches", queryMatches);
        report.put("written", written != null);
        report.put("writeMatches", writeMatches());
        report.put("authorizationIdentity", written != null && open.equals(written.getOpenId()) && union.equals(written.getUnionId()));
        report.put("targetUnchanged", unchanged);
        report.put("originalException", error == failure);
        report.put("safe", safe);
        System.out.println("R44-BIND " + json.writeValueAsString(report));

        assertEquals(expected, calls);
        assertTrue(requestMatches && queryMatches);
        assertTrue(messageMatches && safe);
        if (!shouldWrite || business || scenario == Case.UPDATE_ZERO) assertTrue(unchanged);
        assertEquals(shouldWrite, written != null);
        if (shouldWrite) assertTrue(writeMatches());
        if (business) {
            assertSame(failure, error);
            assertEquals(200, response.getStatus());
            assertEquals(500, json.readTree(response.getContentAsByteArray()).required("code").intValue());
            assertNull(redirect);
        } else if (mobile) {
            assertNull(error);
            assertEquals(200, response.getStatus());
            var reply = json.readTree(response.getContentAsByteArray());
            assertEquals(200, reply.required("code").intValue());
            assertTrue(session.equals(reply.path("data").path(Constants.TOKEN).textValue()));
        } else {
            assertNull(error);
            assertEquals(302, response.getStatus());
            assertTrue(redirected);
            assertEquals(0, response.getContentAsByteArray().length);
        }
    }

    @Test
    public void binding() throws Exception {
        prepareCache();
        prepareData();
        String before = json.writeValueAsString(target);
        List<Logger> loggers = List.of((Logger) LoggerFactory.getLogger(WeChatServiceImpl.class),
                (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class));
        List<Boolean> additive = loggers.stream().map(Logger::isAdditive).toList();
        var capture = new ListAppender<ILoggingEvent>();
        capture.start();
        try (TestMessages ignored = new TestMessages();
             var external = mockStatic(HttpUtils.class, this::exchange)) {
            for (Logger logger : loggers) {
                assertFalse(logger.iteratorForAppenders().hasNext());
                logger.setAdditive(false);
                logger.addAppender(capture);
            }
            check(submit(), before, capture.list);
        } finally {
            for (int i = 0; i < loggers.size(); i++) {
                loggers.get(i).detachAppender(capture);
                loggers.get(i).setAdditive(additive.get(i));
            }
            capture.list.clear();
            capture.stop();
        }
    }
}
