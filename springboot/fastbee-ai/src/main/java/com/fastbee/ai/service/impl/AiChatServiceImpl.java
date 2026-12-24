package com.fastbee.ai.service.impl;

import com.fastbee.ai.agent.AiChatRun;
import com.fastbee.ai.agent.TextAgent;
import com.fastbee.ai.config.AiChatProperties;
import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.service.AiChatService;
import com.fastbee.ai.service.IAiChatSessionService;
import com.fastbee.ai.support.AiChatResult;
import com.fastbee.ai.support.AiStreamEvents;
import com.fastbee.ai.support.AiProblem;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** 管理助手流的限流、启动和收尾。发起模型调用时，预占轮次的事务已经提交。 */
@Service
public class AiChatServiceImpl implements AiChatService {
    private final IAiChatSessionService store;
    private final TextAgent agent;
    private final Semaphore slots;
    private final int perMinute;
    private final Duration deadline;
    private final Map<Long, Deque<Long>> windows = new HashMap<>();

    public AiChatServiceImpl(IAiChatSessionService store, TextAgent agent, AiChatProperties properties) {
        this.store = store;
        this.agent = agent;
        this.slots = new Semaphore(properties.concurrent());
        this.perMinute = properties.perMinute();
        this.deadline = Duration.ofSeconds(properties.timeoutSeconds());
    }

    /** 按登录用户检查一分钟窗口并申请全局名额，超限在创建会话前拒绝。 */
    private synchronized void acquire(long user) {
        long now = System.nanoTime();
        long cutoff = now - Duration.ofMinutes(1).toNanos();
        windows.values().removeIf(times -> times.getLast() <= cutoff);
        Deque<Long> times = windows.getOrDefault(user, new ArrayDeque<>());
        while (!times.isEmpty() && times.getFirst() <= cutoff) times.removeFirst();
        if (times.size() >= perMinute || !slots.tryAcquire()) throw AiProblem.RATE;
        times.add(now);
        windows.put(user, times);
    }

    @Override
    public SseEmitter open(long user, Locale locale, AiChatSendRequest ask) {
        acquire(user);
        AiChatRun run;
        try {
            run = store.begin(user, ask);
        } catch (RuntimeException ex) {
            slots.release();
            throw ex;
        }
        var stream = new Stream(run, locale, new SseEmitter(deadline.toMillis() + 5000));
        try {
            stream.start();
        } catch (RuntimeException ex) {
            stream.finish(AiProblem.from(ex));
        }
        return stream.emitter;
    }

    /** 每条流独占计时任务、上游订阅、输出缓冲和一次终态。 */
    private final class Stream {
        private final AiChatRun run;
        private final Locale locale;
        private final SseEmitter emitter;
        private final long begin = System.nanoTime();
        private final Disposable.Composite jobs = Disposables.composite();
        private final StringBuilder answer = new StringBuilder();
        private Integer input;
        private Integer output;
        private boolean ended;
        private boolean disconnected;

        Stream(AiChatRun run, Locale locale, SseEmitter emitter) {
            this.run = run;
            this.locale = locale;
            this.emitter = emitter;
        }

        /** 先安装断连处理，再发送首帧和订阅上游。 */
        void start() {
            emitter.onTimeout(() -> finish(AiProblem.TIMEOUT));
            emitter.onError(error -> disconnect());
            emitter.onCompletion(() -> disconnect());
            if (!send("RUN_STARTED", Map.of()) || !send("TEXT_MESSAGE_START", Map.of("role", "assistant"))) {
                disconnect();
                return;
            }
            jobs.add(Mono.delay(deadline).publishOn(Schedulers.boundedElastic())
                .subscribe(ignore -> finish(AiProblem.TIMEOUT)));
            jobs.add(Flux.interval(Duration.ofSeconds(8)).publishOn(Schedulers.boundedElastic())
                .subscribe(ignore -> heartbeat()));
            jobs.add(Flux.defer(() -> agent.stream(run)).subscribeOn(Schedulers.boundedElastic())
                .publishOn(Schedulers.boundedElastic(), 8).subscribe(this::append,
                    error -> finish(AiProblem.from(error)),
                    () -> finish(null)));
        }

        private synchronized void heartbeat() {
            if (ended) return;
            try { emitter.send(SseEmitter.event().comment("keep-alive")); }
            catch (Exception ex) { disconnect(); }
        }

        private boolean send(String type, Map<String, String> fields) {
            return AiStreamEvents.send(emitter, run, type, fields);
        }

        /** 背压队列按序消费。已确认终态后丢弃迟到正文及用量。 */
        synchronized void append(TextAgent.Chunk chunk) {
            if (ended) return;
            if (chunk.input() != null) input = chunk.input();
            if (chunk.output() != null) output = chunk.output();
            if (chunk.text().isEmpty()) return;
            if (answer.length() + chunk.text().length() > 262144) {
                finish(AiProblem.UNKNOWN);
                return;
            }
            answer.append(chunk.text());
            if (!send("TEXT_MESSAGE_CONTENT", Map.of("delta", chunk.text()))) disconnect();
        }

        private synchronized void disconnect() {
            disconnected = true;
            finish(AiProblem.CANCELLED);
        }

        /**
         * 模型结束、超时与容器断连竞争同一终态，只有首个回调负责持久化和归还名额。
         * @param problem 为空表示模型正常结束，仍须先确认回答非空且事务已提交
         */
        synchronized void finish(AiProblem problem) {
            if (ended) return;
            ended = true;
            try {
                jobs.dispose();
                if (problem == null && answer.toString().isBlank()) problem = AiProblem.UNKNOWN;
                if (problem == null && !send("TEXT_MESSAGE_END", Map.of())) {
                    disconnected = true;
                    problem = AiProblem.CANCELLED;
                }
                String state = problem == null ? "SUCCESS"
                    : switch (problem.code) {
                        case "CANCELLED", "TIMEOUT", "UNKNOWN" -> problem.code;
                        default -> "FAILED";
                    };
                try {
                    store.finish(run, new AiChatResult(state, answer.toString(), problem == null ? null : problem.code,
                        Duration.ofNanos(System.nanoTime() - begin).toMillis(), input, output));
                } catch (RuntimeException ex) {
                    // 提交结果不明，不能重试或给客户端发送成功终态。
                    problem = AiProblem.UNKNOWN;
                }
                if (problem == null) send("RUN_FINISHED", Map.of());
                else if (!disconnected) {
                    send("RUN_ERROR", Map.of("code", problem.code, "message", problem.text(locale)));
                }
            } finally {
                slots.release();
                emitter.complete();
            }
        }
    }
}
