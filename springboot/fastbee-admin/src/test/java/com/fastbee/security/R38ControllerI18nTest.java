package com.fastbee.security;

import cn.dev33.satoken.exception.NotPermissionException;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.data.controller.SceneController;
import com.fastbee.data.controller.media.PlayerController;
import com.fastbee.data.controller.runtime.DeviceRuntimeController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.SysPermissionService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.Scene;
import com.fastbee.iot.service.IDeviceRuntimeService;
import com.fastbee.iot.service.ISceneService;
import com.fastbee.mq.service.IFunctionInvoke;
import com.fastbee.sip.domain.SipDeviceChannel;
import com.fastbee.sip.mapper.SipDeviceChannelMapper;
import com.fastbee.sip.model.Stream;
import com.fastbee.sip.service.IPlayService;
import com.fastbee.system.service.ISysMenuService;
import com.fastbee.system.service.ISysUserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 通过实际过滤器、权限拦截器、路由及异常处理取回执，外部数据和播放均用进程内替身。 */
public class R38ControllerI18nTest {
    private static final long USER = 38L;
    private static final String DEVICE = "device-38", CHANNEL = "channel-38", URL = "fixture/video.mp4";
    private static final String SCENE = "{\"sceneName\":\"fixture\",\"userId\":999,\"userName\":\"untrusted\"}";
    private static final List<String> LANGUAGES = List.of("en-US", "zh-CN", "en", "zh", "", "xx-INVALID");

    private final ObjectMapper json = new ObjectMapper();
    private final ISysUserService users = mock(ISysUserService.class);
    private final ISysMenuService menus = mock(ISysMenuService.class);
    private final SipDeviceChannelMapper channels = mock(SipDeviceChannelMapper.class);
    private final IPlayService playback = mock(IPlayService.class);
    private final IFunctionInvoke commands = mock(IFunctionInvoke.class);
    private final IDeviceRuntimeService runtime = mock(IDeviceRuntimeService.class);
    private final ISceneService scenes = mock(ISceneService.class);
    private final List<String> differences = new ArrayList<>();
    private TestMessages messages;
    private MockMvc mvc;
    private String token;

    @Before public void setup() throws Exception {
        messages = new TestMessages();
        TestSaToken.start();
        prepare(new SceneController());
    }

    private void prepare(SceneController scene) {
        TokenService tokens = new TokenService();
        TestSaToken.useOrdinaryAccount(tokens);
        SysPermissionService permissions = new SysPermissionService();
        ReflectionTestUtils.setField(permissions, "menuService", menus);
        ReflectionTestUtils.setField(tokens, "userService", users);
        ReflectionTestUtils.setField(tokens, "permissionService", permissions);
        PlayerController player = new PlayerController();
        ReflectionTestUtils.setField(player, "channelMapper", channels);
        ReflectionTestUtils.setField(player, "playService", playback);
        DeviceRuntimeController receipt = new DeviceRuntimeController();
        ReflectionTestUtils.setField(receipt, "functionInvoke", commands);
        ReflectionTestUtils.setField(receipt, "runtimeService", runtime);
        ReflectionTestUtils.setField(scene, "sceneService", scenes);
        mvc = MockMvcBuilders.standaloneSetup(player, receipt, scene)
                .addFilters(new SessionAuthenticationFilter(tokens, PermitAllUrlProperties::new))
                .setLocaleResolver(new I18nConfig().localeResolver())
                .addInterceptors(new SessionPermissionInterceptor())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @After public void cleanup() throws Exception {
        TestSaToken.clear();
        LocaleContextHolder.resetLocaleContext();
        messages.close();
    }

    private void login(String... grants) {
        SysUser user = new SysUser(USER);
        user.setUserName("fixture-user");
        user.setStatus("0");
        when(users.selectUserById(USER)).thenReturn(user);
        when(menus.selectMenuPermsByUserId(USER)).thenReturn(Set.of(grants));
        LoginUser session = new LoginUser(USER, 77L, user, Set.of());
        session.setNeedChangePwd(false);
        token = TestSaToken.bind(session);
    }

    private int calls(Object mock) {
        return mockingDetails(mock).getInvocations().size();
    }

    private JsonNode check(MockHttpServletRequestBuilder request, String language, String scenario,
                           int code, Class<?> exception, String zh, String en) throws Exception {
        clearInvocations(users, menus, channels, playback, scenes, commands, runtime);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (!language.isEmpty()) request.header(Constants.LANGUAGE, language);
        var result = mvc.perform(request.accept(MediaType.APPLICATION_JSON)).andReturn();
        var http = result.getResponse();
        var body = json.readTree(http.getContentAsString(StandardCharsets.UTF_8));
        var error = result.getResolvedException();
        var req = result.getRequest();
        var record = json.createObjectNode();
        record.put("method", req.getMethod()).put("path", req.getRequestURI()).put("case", scenario)
                .put("language", language).put("authenticated", token != null).put("http", http.getStatus())
                .put("exception", error == null ? "" : error.getClass().getName());
        record.put("type", http.getContentType()).put("routed", result.getHandler() != null);
        record.set("params", json.valueToTree(req.getParameterMap()));
        record.set("body", body);
        record.putObject("calls").put("user", calls(users)).put("menu", calls(menus))
                .put("channel", calls(channels)).put("play", calls(playback))
                .put("insert", calls(scenes)).put("invoke", calls(commands)).put("runtime", calls(runtime));
        System.out.println("R38-HTTP " + record);
        assertEquals(200, http.getStatus());
        assertTrue(MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(http.getContentType())));
        assertEquals(code != 401, result.getHandler() != null);
        assertEquals(code, body.path("code").asInt());
        assertEquals(exception, error == null ? null : error.getClass());
        assertEquals(body.has("data") ? 3 : 2, body.size());
        if (code != 200) assertFalse(body.has("data"));
        if (token == null) verifyNoInteractions(users, menus);
        else {
            verify(users).selectUserById(USER);
            verify(menus).selectMenuPermsByUserId(USER);
        }
        verifyNoInteractions(commands, runtime);
        String expected = language.startsWith("en") ? en : zh;
        if (code == 401) expected = language.startsWith("en") ? "Please log in and try again" : "请登录后重试";
        if (code == 403) expected = language.startsWith("en")
                ? "Permission denied. Contact your administrator." : "没有权限，请联系管理员授权";
        // 一组请求全部留证后再报告文案差异，避免首条不一致遮住其他分支。
        if (!expected.equals(body.path("msg").asText())) differences.add(scenario + "/" + language);
        return body;
    }

    @Test public void bigScreenRequiresAnAddress() throws Exception { video("getBigScreenUrl"); }
    @Test public void playAcceptsAStreamWithoutTheBigScreenAddress() throws Exception { video("play"); }

    private void video(String action) throws Exception {
        String path = "/sip/player/" + action + "/" + DEVICE + "/" + CHANNEL;
        for (String scenario : List.of("anonymous", "no-grant", "other-tenant", "other-channel",
                "no-stream", "no-address", "available")) {
            if ("no-grant".equals(scenario)) login();
            if ("other-tenant".equals(scenario)) login("iot:video:list");
            SipDeviceChannel row = new SipDeviceChannel();
            row.setDeviceSipId(DEVICE);
            row.setChannelSipId("other-channel".equals(scenario) ? "other" : CHANNEL);
            row.setTenantId("other-tenant".equals(scenario) ? 99L : USER);
            when(channels.selectSipDeviceChannelList(any())).thenReturn(List.of(row));
            Stream stream = new Stream();
            stream.setStreamId("fixture-stream");
            if ("available".equals(scenario)) stream.setHttps_fmp4(URL);
            when(playback.play(DEVICE, CHANNEL, false)).thenReturn("no-stream".equals(scenario) ? null : stream);
            boolean denied = scenario.startsWith("other-");
            boolean missing = "no-stream".equals(scenario)
                    || ("no-address".equals(scenario) && "getBigScreenUrl".equals(action));
            int code = token == null ? 401 : denied || "no-grant".equals(scenario) ? 403 : missing ? 500 : 200;
            for (String language : LANGUAGES) {
                var body = check(get(path), language, scenario, code, denied ? AccessDeniedException.class
                                : "no-grant".equals(scenario) ? NotPermissionException.class : null,
                        missing ? "视频流暂不可用" : "success!",
                        missing ? "The video stream is temporarily unavailable." : "success!");
                if (code == 401 || "no-grant".equals(scenario)) verifyNoInteractions(channels);
                else {
                    var query = ArgumentCaptor.forClass(SipDeviceChannel.class);
                    verify(channels).selectSipDeviceChannelList(query.capture());
                    assertEquals(DEVICE, query.getValue().getDeviceSipId());
                    assertEquals(CHANNEL, query.getValue().getChannelSipId());
                    assertEquals(Long.valueOf(USER), query.getValue().getTenantId());
                }
                if (code == 200 || code == 500) verify(playback).play(DEVICE, CHANNEL, false);
                verifyNoMoreInteractions(channels, playback, scenes);
                if (code == 200) {
                    JsonNode expected = json.valueToTree("play".equals(action) ? stream : URL);
                    assertEquals(expected, body.get("data"));
                }
            }
        }
        assertTrue(differences.toString(), differences.isEmpty());
    }

    @Test public void receiptUsesTheExistingBlankChecksWithoutInvokingServices() throws Exception {
        receipt("anonymous", null, null, 401, "", "");
        login(); // 该 GET 没有生效的操作权限注解。
        String[] absent = {null, "", " \t "};
        for (int i = 0; i < absent.length; i++) {
            receipt("serial-" + i, absent[i], "message-38", 500,
                    "设备编号不能为空", "The device number cannot be empty");
            receipt("message-" + i, "serial-38", absent[i], 500,
                    "消息id为空", "The message id is empty");
            receipt("both-" + i, absent[i], absent[i], 500,
                    "设备编号和消息 ID 均不能为空", "The device number and message ID cannot be empty.");
        }
        receipt("valid", "serial-38", "message-38", 200, "操作成功", "操作成功");
        assertTrue(differences.toString(), differences.isEmpty());
    }

    private void receipt(String scenario, String serial, String message, int code, String zh, String en) throws Exception {
        for (String language : LANGUAGES) {
            var request = get("/iot/runtime/fun/get");
            if (serial != null) request.queryParam("serialNumber", serial);
            if (message != null) request.queryParam("messageId", message);
            var body = check(request, language, scenario, code, code == 500 ? ServiceException.class : null, zh, en);
            assertFalse(body.has("data"));
            verifyNoInteractions(channels, playback, scenes);
        }
    }

    @Test public void sceneUsesTheAuthenticatedOwnerAfterPermissionChecks() throws Exception {
        when(scenes.insertScene(any())).thenReturn(1);
        for (String scenario : List.of("anonymous", "no-grant", "complete")) {
            if ("no-grant".equals(scenario)) login();
            if ("complete".equals(scenario)) login("iot:scene:add");
            int code = token == null ? 401 : "no-grant".equals(scenario) ? 403 : 200;
            for (String language : LANGUAGES) {
                var request = post("/iot/scene").contentType(MediaType.APPLICATION_JSON).content(SCENE);
                var body = check(request, language, scenario, code, code == 403 ? NotPermissionException.class : null,
                        "操作成功", "操作成功");
                assertFalse(body.has("data"));
                if (code == 200) {
                    var added = ArgumentCaptor.forClass(Scene.class);
                    verify(scenes).insertScene(added.capture());
                    assertEquals(Long.valueOf(USER), added.getValue().getUserId());
                    assertEquals("fixture-user", added.getValue().getUserName());
                    assertEquals("fixture", added.getValue().getSceneName());
                }
                verifyNoMoreInteractions(scenes, channels, playback);
            }
        }
        assertTrue(differences.toString(), differences.isEmpty());
    }

    @Test public void isolatedMissingContextStillReturnsTheLocalizedError() throws Exception {
        // 正常认证不会产生这两种上下文。保留真实过滤与权限拦截，单独模拟控制器读取异常。
        login("iot:scene:add");
        for (String scenario : List.of("isolated-no-context", "isolated-no-user")) {
            prepare(new SceneController() {
                @Override public LoginUser getLoginUser() {
                    return "isolated-no-context".equals(scenario) ? null : new LoginUser();
                }
            });
            for (String language : LANGUAGES) {
                var request = post("/iot/scene").contentType(MediaType.APPLICATION_JSON).content(SCENE);
                check(request, language, scenario, 500, null, "请登录后重试", "Please log in and try again");
                verifyNoInteractions(scenes, channels, playback);
            }
        }
        assertTrue(differences.toString(), differences.isEmpty());
    }
}
