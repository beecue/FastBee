package com.fastbee.ai.agent;

import com.fastbee.ai.domain.AiModel;
import com.fastbee.ai.domain.AiProvider;
import com.fastbee.ai.model.AiTextModels;
import com.fastbee.ai.support.AiProblem;
import io.agentscope.core.message.*;
import io.agentscope.core.model.*;
import io.agentscope.core.model.transport.HttpRequest;
import io.agentscope.core.model.transport.HttpResponse;
import io.agentscope.core.model.transport.HttpTransport;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import static org.junit.jupiter.api.Assertions.*;

/** 两种文本模型共用受控离线传输，不连接厂商。 */
public class TextAgentTest {
    public static final String FIRST = "设备每分钟上报 2 次";
    public static final String NEXT = "它一小时上报几次";
    public static AiModel config() {
        return new AiModel(1, 2, "text-model", "Test", 4096, 512, BigDecimal.ONE, BigDecimal.ONE, true, true);
    }
    public static AiChatRun run(String adapter, List<AiChatTurn> history) {
        AiProvider p = new AiProvider(2, "demo", "Demo", adapter, adapter.equals("OPENAI")
            ? "https://example.org/v1" : "https://dashscope.aliyuncs.com", true, "");
        return new AiChatRun(7, UUID.randomUUID().toString(), UUID.randomUUID().toString(), history.size() + 1,
            9007199254740993L, p, config(), history, history.isEmpty() ? FIRST : NEXT);
    }
    static ChatResponse part(String text, String reason) {
        return ChatResponse.builder().id("mock").content(List.of(TextBlock.builder().text(text).build()))
            .finishReason(reason).build();
    }

    @Test void harnessUsesOnlyThisConversationAndOrderedText() {
        List<List<String>> questions = new ArrayList<>();
        Model fake = new Model() {
            public String getModelName() { return "text-model"; }
            public Flux<ChatResponse> stream(List<Msg> msgs, List<ToolSchema> tools, GenerateOptions opts) {
                assertTrue(tools.isEmpty());
                assertEquals(MsgRole.SYSTEM, msgs.getFirst().getRole());
                questions.add(msgs.stream().map(Msg::getTextContent).toList());
                return Flux.just(part("收到", null), part("了", "stop"));
            }
        };
        for (List<AiChatTurn> turns : List.of(List.<AiChatTurn>of(), List.of(new AiChatTurn(FIRST, "收到了")), List.<AiChatTurn>of())) {
            assertEquals(List.of("收到", "了"), TextAgent.execute(run("OPENAI", turns), fake)
                .map(TextAgent.Chunk::text).collectList().block(Duration.ofSeconds(15)));
        }
        assertEquals(List.of(List.of(TextAgent.PROMPT, FIRST), List.of(TextAgent.PROMPT, FIRST, "收到了", NEXT),
                             List.of(TextAgent.PROMPT, FIRST)), questions);
    }

    @Test void bothSdkAdaptersUseOnlyTheSuppliedOfflineTransport() {
        for (String adapter : List.of("OPENAI", "DASHSCOPE")) {
            var run = run(adapter, List.of());
            AtomicInteger calls = new AtomicInteger();
            HttpTransport fake = new HttpTransport() {
                public HttpResponse execute(HttpRequest request) { throw new AssertionError("non-streaming"); }
                public void close() {}
                public Flux<String> stream(HttpRequest request) {
                    calls.incrementAndGet();
                    assertTrue(request.getUrl().startsWith(run.provider().endpoint() + "/"));
                    assertFalse(request.getBody().contains("\"tools\":[{"));
                    String result = """
                        {"id":"1","choices":[{"index":0,"delta":{"role":"assistant","content":"中文"},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":1}}
                        """;
                    if (adapter.equals("DASHSCOPE")) result = """
                        {"request_id":"1","output":{"choices":[{"message":{"role":"assistant","content":"中文"},"finish_reason":"stop"}]},"usage":{"input_tokens":3,"output_tokens":1}}
                        """;
                    return Flux.just(result);
                }
            };
            Model model = AiTextModels.adapter(run, "offline-only", fake);
            var items = TextAgent.execute(run, model).collectList().block(Duration.ofSeconds(15));
            assertEquals(1, calls.get());
            assertEquals("中文", items.getFirst().text());
            assertEquals(3, items.getLast().input());
            assertEquals(1, items.getLast().output());
        }
    }

    @Test void keepsOnlyCompleteRecentTurns() {
        var recent = new AiChatTurn("q", "a");
        assertEquals(List.of(recent), TextAgent.context(List.of(recent, new AiChatTurn("x".repeat(5000), "a"),
            new AiChatTurn("old", "expired")), config(), NEXT));
        assertThrows(AiProblem.class, () -> TextAgent.context(List.of(), config(), "问".repeat(2000)));
    }

    @Test void cancellingTheHarnessReleasesBothPendingSdkTransports() throws Exception {
        for (String adapter : List.of("OPENAI", "DASHSCOPE")) {
            var run = run(adapter, List.of());
            var started = new java.util.concurrent.CountDownLatch(1);
            var cancelled = new java.util.concurrent.CountDownLatch(1);
            var calls = new AtomicInteger();
            var transport = new HttpTransport() {
                public HttpResponse execute(HttpRequest request) { throw new AssertionError("unexpected request"); }
                public void close() {}
                public Flux<String> stream(HttpRequest request) {
                    calls.incrementAndGet();
                    return Flux.<String>never().doOnSubscribe(subscription -> started.countDown())
                        .doOnCancel(cancelled::countDown);
                }
            };
            var model = AiTextModels.adapter(run, "offline-only", transport);
            var pending = TextAgent.execute(run, model).subscribe();
            try {
                assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS), adapter);
            } finally {
                pending.dispose();
            }
            assertTrue(cancelled.await(5, java.util.concurrent.TimeUnit.SECONDS), adapter);
            assertEquals(1, calls.get());
        }
    }

    @Test void adapterFailuresAndIncompleteStopsRemainDistinctWithoutRetry() {
        for (String adapter : List.of("OPENAI", "DASHSCOPE")) {
            var run = run(adapter, List.of());
            for (String mode : List.of("idle", "http", "cancel", "failure", "length", "missing")) {
                var calls = new AtomicInteger();
                var transport = new HttpTransport() {
                    public HttpResponse execute(HttpRequest request) { throw new AssertionError("unexpected request"); }
                    public void close() {}
                    public Flux<String> stream(HttpRequest request) {
                        calls.incrementAndGet();
                        String reason = mode.equals("length") ? "\"length\"" : "null";
                        String data = adapter.equals("OPENAI")
                            ? "{\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"片段\"},\"finish_reason\":" + reason + "}]}"
                            : "{\"request_id\":\"1\",\"output\":{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"片段\"},\"finish_reason\":" + reason + "}]}}";
                        return switch (mode) {
                            case "idle" -> Flux.error(new java.util.concurrent.TimeoutException("synthetic-private"));
                            case "http" -> Flux.error(new java.net.http.HttpTimeoutException("synthetic-private"));
                            case "cancel" -> Flux.error(new java.util.concurrent.CancellationException("synthetic-private"));
                            case "failure" -> Flux.error(new IllegalStateException("synthetic-private"));
                            default -> Flux.just(data);
                        };
                    }
                };
                var model = AiTextModels.adapter(run, "offline-only", transport);
                var ex = assertThrows(AiProblem.class, () ->
                    TextAgent.execute(run, model).collectList().block(Duration.ofSeconds(15)), adapter + mode);
                AiProblem expected = switch (mode) {
                    case "idle", "http" -> AiProblem.TIMEOUT;
                    case "cancel" -> AiProblem.CANCELLED;
                    case "failure" -> AiProblem.FAILED;
                    default -> AiProblem.UNKNOWN;
                };
                assertSame(expected, ex, adapter + mode);
                assertEquals(1, calls.get());
            }
        }
    }
}
