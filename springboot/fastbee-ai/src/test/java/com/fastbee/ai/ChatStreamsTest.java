package com.fastbee.ai;

import com.fastbee.ai.agent.*;
import com.fastbee.ai.config.AiChatProperties;
import com.fastbee.ai.controller.AiChatController;
import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.service.IAiChatSessionService;
import com.fastbee.ai.service.impl.AiChatServiceImpl;
import com.fastbee.ai.support.*;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.SecurityUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.AsyncEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

/** 只在进程内运行 MVC、SSE 和流生命周期。登录身份由请求属性提供，不代替鉴权联验。 */
class ChatStreamsTest {
    private final IAiChatSessionService records = mock(IAiChatSessionService.class);
    private final TextAgent agent = mock(TextAgent.class);
    private final AiChatRun run = TextAgentTest.run("OPENAI", List.of());
    private final AiChatSendRequest ask = new AiChatSendRequest(run.request(), null, run.question());
    private final ObjectMapper json = new ObjectMapper();

    private MockMvc mvc(int timeoutSeconds) {
        var streams = new AiChatServiceImpl(records, agent, new AiChatProperties(1, 12, timeoutSeconds));
        return MockMvcBuilders.standaloneSetup(new AiChatController(streams))
            .setControllerAdvice(new AiExceptionHandler()).build();
    }

    private MvcResult send(MockMvc mvc) throws Exception {
        return send(mvc, Locale.ENGLISH);
    }

    private MvcResult send(MockMvc mvc, Locale language) throws Exception {
        LoginUser login = new LoginUser();
        login.setUserId(run.user());
        return mvc.perform(post("/ai/chat/send/stream")
            .requestAttr(SecurityUtils.LOGIN_USER_ATTRIBUTE, login)
            .locale(language).header("X-Fastbee-AI-Protocol", "agui-v1")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(ask))).andReturn();
    }

    private MvcResult open(Flux<TextAgent.Chunk> model, int timeoutSeconds) throws Exception {
        when(records.begin(run.user(), ask)).thenReturn(run);
        when(agent.stream(run)).thenReturn(model);
        var result = send(mvc(timeoutSeconds));
        request().asyncStarted().match(result);
        return result;
    }

    private List<JsonNode> events(MvcResult result) throws IOException {
        List<JsonNode> frames = new ArrayList<>();
        String text = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        for (String line : text.lines().filter(s -> s.startsWith("data:")).toList()) {
            var frame = json.readTree(line.substring(5));
            assertEquals(run.session(), frame.path("threadId").textValue());
            assertEquals(run.request(), frame.path("runId").textValue());
            assertEquals(Long.toString(run.messageId()), frame.path("messageId").textValue());
            frames.add(frame);
        }
        return frames;
    }

    private AiChatResult onlyWrite(String state) {
        var result = ArgumentCaptor.forClass(AiChatResult.class);
        verify(records).finish(eq(run), result.capture());
        verify(agent).stream(run);
        assertEquals(state, result.getValue().status());
        return result.getValue();
    }

    @Test void flushesBeforeCompletionAndPersistsExactlyOneFullAnswer() throws Exception {
        var gate = Sinks.<Void>empty();
        var result = open(Flux.just(new TextAgent.Chunk("每小时", null, null))
            .concatWith(gate.asMono().thenReturn(new TextAgent.Chunk("一百二十次", 8, 5))), 10);
        try {
            await().atMost(Duration.ofSeconds(4)).untilAsserted(() ->
                assertTrue(result.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("每小时")));
            assertEquals(3, events(result).size());
            verify(records, never()).finish(any(), any());
        } finally {
            gate.tryEmitEmpty();
        }
        result.getAsyncResult(5000);
        var frames = events(result);
        assertEquals(List.of("RUN_STARTED", "TEXT_MESSAGE_START", "TEXT_MESSAGE_CONTENT",
                "TEXT_MESSAGE_CONTENT", "TEXT_MESSAGE_END", "RUN_FINISHED"),
            frames.stream().map(n -> n.path("type").asText()).toList());
        assertEquals("每小时", frames.get(2).path("delta").textValue());
        assertEquals("一百二十次", frames.get(3).path("delta").textValue());
        var saved = onlyWrite("SUCCESS");
        assertEquals("每小时一百二十次", saved.answer());
        assertEquals(8, saved.input());
        assertEquals(5, saved.output());
    }

    @Test void timeoutCancelsPendingModelAndEndsWithOneError() throws Exception {
        var cancelled = new AtomicBoolean();
        var result = open(Flux.<TextAgent.Chunk>never().doOnCancel(() -> cancelled.set(true)), 1);
        result.getAsyncResult(5000);
        assertTrue(cancelled.get());
        var frames = events(result);
        assertEquals(3, frames.size());
        assertEquals("RUN_ERROR", frames.getLast().path("type").asText());
        assertEquals("TIMEOUT", frames.getLast().path("code").asText());
        assertEquals(AiProblem.TIMEOUT.text(Locale.ENGLISH), frames.getLast().path("message").asText());
        assertNull(onlyWrite("TIMEOUT").input());
    }

    @Test void disconnectReleasesSlotAndLateCallbacksDoNotRewriteResult() throws Exception {
        var cancelled = new AtomicBoolean();
        when(records.begin(run.user(), ask)).thenReturn(run);
        when(agent.stream(run)).thenReturn(Flux.just(new TextAgent.Chunk("首段", null, null))
            .concatWith(Flux.never()).doOnCancel(() -> cancelled.set(true)));
        var mvc = mvc(10);
        var result = send(mvc);
        await().atMost(Duration.ofSeconds(4)).untilAsserted(() ->
            assertTrue(result.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("首段")));
        // 唯一名额被占用时，第二个请求不得进入存储层或再次调用模型。
        var concurrent = send(mvc);
        assertEquals("RATE", json.readTree(concurrent.getResponse().getContentAsByteArray()).path("errorCode").asText());
        verify(records).begin(run.user(), ask);
        var context = (MockAsyncContext) result.getRequest().getAsyncContext();
        var event = new AsyncEvent(context, new IOException("模拟断连"));
        var listeners = List.copyOf(context.getListeners());
        assertFalse(listeners.isEmpty());
        for (var listener : listeners) listener.onError(event);
        for (var listener : listeners) listener.onComplete(event);
        assertTrue(cancelled.get());
        assertEquals("首段", onlyWrite("CANCELLED").answer());
        assertEquals(3, events(result).size());
        // 模拟重复请求被存储层拒绝。请求已进入 begin，证明先前占用的名额已归还。
        when(records.begin(run.user(), ask)).thenThrow(AiProblem.REPLAY);
        var replay = send(mvc);
        assertEquals("REPLAY", json.readTree(replay.getResponse().getContentAsByteArray()).path("errorCode").asText());
        verify(records, times(2)).begin(run.user(), ask);
        verify(records).finish(eq(run), any());
        verifyNoMoreInteractions(agent);
    }

    @Test void providerFailureIsSanitizedWithoutSuccessOrReplay() throws Exception {
        var result = open(Flux.error(new IllegalStateException("synthetic-upstream-detail")), 10);
        result.getAsyncResult(5000);
        var frames = events(result);
        assertEquals(3, frames.size());
        assertEquals("RUN_ERROR", frames.getLast().path("type").asText());
        assertEquals("FAILED", frames.getLast().path("code").asText());
        assertFalse(frames.toString().contains("synthetic-upstream-detail"));
        onlyWrite("FAILED");
    }

    @Test void uncertainCommitNeverEmitsFinishedOrResends() throws Exception {
        doThrow(new IllegalStateException("synthetic-storage-detail")).when(records).finish(eq(run), any());
        var result = open(Flux.just(new TextAgent.Chunk("已生成", null, null)), 10);
        result.getAsyncResult(5000);
        var frames = events(result);
        assertEquals("RUN_ERROR", frames.getLast().path("type").asText());
        assertEquals("UNKNOWN", frames.getLast().path("code").asText());
        assertFalse(frames.toString().contains("synthetic-storage-detail"));
        assertFalse(frames.stream().anyMatch(n -> "RUN_FINISHED".equals(n.path("type").asText())));
        onlyWrite("SUCCESS"); // 唯一一次尝试保存时模型已结束，真实提交结果未知。
    }

    @Test void upstreamTerminalIsSavedAndReportedOnceInRequestLanguage() throws Exception {
        var mvc = mvc(10);
        for (var problem : List.of(AiProblem.TIMEOUT, AiProblem.UNKNOWN, AiProblem.CANCELLED, AiProblem.FAILED)) {
            clearInvocations(records, agent);
            when(records.begin(run.user(), ask)).thenReturn(run);
            Throwable cause = switch (problem.code) {
                case "TIMEOUT" -> new RuntimeException(new java.net.http.HttpTimeoutException("private"));
                case "CANCELLED" -> new java.util.concurrent.CancellationException("private");
                case "FAILED" -> new IllegalStateException("private");
                default -> problem;
            };
            when(agent.stream(run)).thenReturn(Flux.just(new TextAgent.Chunk("部分", null, null))
                .concatWith(Flux.error(cause)));
            var response = send(mvc, Locale.CHINA);
            response.getAsyncResult(5000);
            var frames = events(response);
            assertEquals(4, frames.size());
            assertEquals("RUN_ERROR", frames.getLast().path("type").asText());
            assertEquals(problem.code, frames.getLast().path("code").asText());
            assertEquals(problem.text(Locale.CHINA), frames.getLast().path("message").asText());
            assertFalse(frames.toString().contains("private"));
            assertEquals(problem.code, onlyWrite(problem.code).error());
        }
    }
}
