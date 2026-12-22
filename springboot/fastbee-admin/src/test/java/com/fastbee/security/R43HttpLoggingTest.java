package com.fastbee.security;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.utils.http.HttpUtils;
import com.fastbee.data.controller.wechat.WeChatController;
import com.fastbee.iot.domain.SocialPlatform;
import com.fastbee.iot.service.ISocialLoginService;
import com.fastbee.iot.service.ISocialPlatformService;
import com.fastbee.iot.wechat.impl.WeChatServiceImpl;
import com.fastbee.security.isolatedhttp.Handler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

/** 在连接层隔离。真实 HTTP 工具的日志只进入内存，不把事件内容带入断言或报告。 */
@RunWith(Parameterized.class)
public class R43HttpLoggingTest {
    enum Case {
        DEFAULT, EXPLICIT, CONNECT, TIMEOUT, PARTIAL, RUNTIME, CLOSE,
        QUERY, WRITE_ERROR, WRITER_IO, DISCONNECT, EXPIRED
    }

    @Parameterized.Parameters(name = "{index} {0} {1}")
    public static List<Object[]> cases() {
        List<Object[]> rows = new ArrayList<>();
        for (String operation : List.of("sendGet", "sendPost", "sendSSLPost")) {
            for (Case scenario : List.of(Case.DEFAULT, Case.EXPLICIT, Case.CONNECT, Case.TIMEOUT,
                    Case.PARTIAL, Case.RUNTIME, Case.CLOSE)) {
                rows.add(new Object[]{operation, scenario});
            }
        }
        rows.add(new Object[]{"sendGet", Case.QUERY});
        rows.add(new Object[]{"sendPost", Case.WRITE_ERROR});
        rows.add(new Object[]{"sendPost", Case.WRITER_IO});
        rows.add(new Object[]{"sendSSLPost", Case.DISCONNECT});
        rows.add(new Object[]{"微信绑定回调", Case.EXPIRED});
        return rows;
    }

    private static final String PACKAGES = "java.protocol.handler.pkgs";
    private static String previous;
    private final String operation;
    private final Case scenario;
    private final String marker = UUID.randomUUID().toString();
    private final String endpoint = "isolatedhttp://local/" + marker;
    private final String param = "item=" + marker;
    private final String first = "响应" + marker;
    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();

    public R43HttpLoggingTest(String operation, Case scenario) {
        this.operation = operation;
        this.scenario = scenario;
    }

    @BeforeClass
    public static void registerProtocol() {
        previous = System.getProperty(PACKAGES);
        System.setProperty(PACKAGES, "com.fastbee.security" + (previous == null ? "" : "|" + previous));
    }

    @AfterClass
    public static void restoreProtocol() {
        if (previous == null) System.clearProperty(PACKAGES);
        else System.setProperty(PACKAGES, previous);
    }

    private <T extends Exception> T problem(T error) {
        error.initCause(new IllegalArgumentException(marker));
        return error;
    }

    private InputStream input(Charset charset, boolean ssl) {
        String content = first + "\n" + (scenario == Case.PARTIAL ? "" : "末行");
        if (ssl) content = new String(content.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        var bytes = new ByteArrayInputStream(content.getBytes(charset));
        return new InputStream() {
            @Override public int read() throws IOException {
                if (scenario == Case.TIMEOUT) throw problem(new SocketTimeoutException(marker));
                if (scenario == Case.RUNTIME) throw problem(new IllegalStateException(marker));
                if (scenario == Case.PARTIAL && bytes.available() == 0) throw problem(new IOException(marker));
                return bytes.read();
            }
            @Override public void close() throws IOException {
                if (scenario == Case.CLOSE) throw problem(new IOException(marker));
            }
        };
    }

    private void exercise() throws Exception {
        boolean post = operation.equals("sendPost");
        boolean ssl = operation.equals("sendSSLPost");
        boolean query = ssl || (!post && scenario != Case.DEFAULT);
        var connection = mock(HttpsURLConnection.class);
        when(connection.getURL()).thenReturn(new URL(endpoint + (query ? "?" + param : "")));
        Handler.bind(connection);
        var written = new ByteArrayOutputStream();
        var stream = new OutputStream() {
            private boolean failed;
            @Override public void write(int b) throws IOException {
                if (scenario == Case.WRITE_ERROR) {
                    if (failed) return;
                    failed = true;
                    throw problem(new IllegalStateException(marker));
                }
                if (scenario == Case.WRITER_IO) throw problem(new IOException(marker));
                written.write(b);
            }
        };
        if (scenario == Case.CONNECT) {
            if (post) when(connection.getOutputStream()).thenThrow(problem(new ConnectException(marker)));
            else doThrow(problem(new ConnectException(marker))).when(connection).connect();
        } else {
            when(connection.getOutputStream()).thenReturn(stream);
        }
        if (scenario == Case.DISCONNECT) {
            doThrow(problem(new IllegalStateException(marker))).when(connection).disconnect();
        }
        Charset charset = ssl ? Charset.defaultCharset() :
                !post && scenario == Case.EXPLICIT ? StandardCharsets.UTF_16LE : StandardCharsets.UTF_8;
        when(connection.getInputStream()).thenReturn(input(charset, ssl));
        String contentType = "application/json";
        String received = switch (operation) {
            case "sendGet" -> switch (scenario) {
                case DEFAULT -> HttpUtils.sendGet(endpoint);
                case QUERY -> HttpUtils.sendGet(endpoint, param);
                default -> HttpUtils.sendGet(endpoint, param, charset.name());
            };
            case "sendPost" -> scenario == Case.DEFAULT ? HttpUtils.sendPost(endpoint, param)
                    : HttpUtils.sendPost(endpoint, param, contentType);
            case "sendSSLPost" -> scenario == Case.DEFAULT ? HttpUtils.sendSSLPost(endpoint, param)
                    : HttpUtils.sendSSLPost(endpoint, param, contentType);
            default -> throw new AssertionError();
        };
        String expected = switch (scenario) {
            case CONNECT, RUNTIME, TIMEOUT, WRITE_ERROR -> "";
            case PARTIAL -> first;
            default -> first + "末行";
        };
        assertTrue("返回契约", expected.equals(received));
        verify(connection).setRequestProperty("accept", "*/*");
        verify(connection).setRequestProperty("connection", "Keep-Alive");
        if (!post) verify(connection).connect();
        if (post || ssl) {
            verify(connection).setRequestProperty("Content-Type",
                    scenario == Case.DEFAULT ? "application/x-www-form-urlencoded" : contentType);
            verify(connection).setRequestProperty("Accept-Charset", "utf-8");
            verify(connection).setDoInput(true);
            verify(connection).setDoOutput(true);
        }
        if (post) {
            verify(connection).getOutputStream();
            boolean empty = scenario == Case.CONNECT || scenario == Case.WRITE_ERROR || scenario == Case.WRITER_IO;
            assertTrue("发送内容", (empty ? "" : param).equals(written.toString(Charset.defaultCharset())));
        } else {
            verify(connection, never()).getOutputStream();
        }
        if (ssl && (scenario == Case.DEFAULT || scenario == Case.EXPLICIT || scenario == Case.CLOSE
                || scenario == Case.DISCONNECT)) verify(connection).disconnect();
    }

    private void callback() throws Exception {
        var platform = mock(ISocialPlatformService.class);
        var cache = mock(RedisCache.class);
        var social = mock(ISocialLoginService.class);
        var service = new WeChatServiceImpl();
        setField(service, "socialPlatformService", platform);
        setField(service, "redisCache", cache);
        setField(service, "socialLoginService", social);
        var site = new SocialPlatform();
        String redirect = "https://profile.invalid/user/profile?wxBindMsgId=";
        site.setRedirectLoginUri(redirect);
        when(platform.selectSocialPlatformByPlatform(any())).thenReturn(site);
        try (var messages = new TestMessages()) {
            String result = service.wxBindCallback(marker, marker, marker, new MockHttpServletRequest(),
                    new MockHttpServletResponse());
            assertTrue(result.startsWith(redirect));
            String id = result.substring(redirect.length());
            assertTrue(id.matches("[0-9a-fA-F]{32}"));
            String key = R45WeChatResultTest.PREFIX + id;
            verify(cache).getCacheObject(anyString());
            verify(cache).setCacheObject(key, "EXPIRED", 60, java.util.concurrent.TimeUnit.SECONDS);
            verifyNoInteractions(social);
            when(cache.getCacheObject(key)).thenReturn("EXPIRED");
            var controller = new WeChatController();
            setField(controller, "weChatService", service);
            var reply = R45WeChatResultTest.readResult(controller, 301L, id, "zh-CN");
            assertEquals(500, reply.path("code").intValue());
            assertEquals("二维码已失效，请重新点击绑定", reply.path("msg").textValue());
        }
    }

    private void verifyLogs() throws Exception {
        String phase = switch (scenario) {
            case CONNECT -> "连接";
            case RUNTIME, TIMEOUT, PARTIAL -> "读取";
            case WRITE_ERROR -> "发送";
            case DISCONNECT, CLOSE -> "关闭";
            default -> null;
        };
        String type = switch (scenario) {
            case CONNECT -> "ConnectException";
            case TIMEOUT -> "SocketTimeoutException";
            case CLOSE, PARTIAL -> "IOException";
            case RUNTIME, WRITE_ERROR, DISCONNECT -> "IllegalStateException";
            default -> "";
        };
        int templates = 0, arguments = 0, formatted = 0, exceptions = 0, details = 0, errors = 0;
        boolean operationPresent = true, stagePresent = false;
        for (var event : captured.list) {
            if (event.getMessage().contains(marker)) templates++;
            if (Arrays.deepToString(event.getArgumentArray()).contains(marker)) arguments++;
            String text = event.getFormattedMessage();
            if (text.contains(marker)) formatted++;
            if (event.getThrowableProxy() != null) {
                exceptions++;
                if (ThrowableProxyUtil.asString(event.getThrowableProxy()).contains(marker)) details++;
            }
            operationPresent &= text.contains(operation);
            if (event.getLevel() == Level.ERROR) {
                errors++;
                stagePresent |= phase != null && text.contains(phase) && text.contains(type);
            }
        }
        var report = new LinkedHashMap<String, Object>();
        report.put("operation", operation);
        report.put("scenario", scenario);
        report.put("contract", true);
        report.put("events", captured.list.size());
        report.put("errors", errors);
        report.put("templates", templates);
        report.put("arguments", arguments);
        report.put("formatted", formatted);
        report.put("throwables", exceptions);
        report.put("details", details);
        report.put("operationPresent", operationPresent);
        report.put("phaseAndType", stagePresent);
        System.out.println("R43-LOG " + new ObjectMapper().writeValueAsString(report));
        assertEquals(0, templates + arguments + formatted + exceptions + details);
        assertTrue(operationPresent);
        assertEquals(phase == null ? 0 : 1, errors);
        assertEquals(phase != null, stagePresent);
        assertEquals(scenario == Case.EXPIRED ? 1 : "关闭".equals(phase) ? 3 : 2, captured.list.size());
    }

    @Test
    public void logs() throws Exception {
        boolean callback = scenario == Case.EXPIRED;
        Logger logger = (Logger) LoggerFactory.getLogger(callback ? WeChatServiceImpl.class : HttpUtils.class);
        Level level = logger.getLevel();
        boolean additive = logger.isAdditive();
        assertFalse("测试日志必须只留在内存", logger.iteratorForAppenders().hasNext());
        captured.start();
        try {
            logger.setAdditive(false);
            logger.setLevel(Level.ALL);
            logger.addAppender(captured);
            if (callback) callback();
            else exercise();
            verifyLogs();
        } finally {
            Handler.clear();
            logger.detachAppender(captured);
            logger.setLevel(level);
            logger.setAdditive(additive);
            captured.list.clear();
            captured.stop();
        }
    }
}
