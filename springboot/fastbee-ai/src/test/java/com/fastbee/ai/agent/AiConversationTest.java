package com.fastbee.ai.agent;

import com.fastbee.ai.controller.AiChatController;
import com.fastbee.ai.domain.AiChatSession;
import com.fastbee.ai.domain.AiModel;
import com.fastbee.ai.domain.AiProvider;
import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.mapper.*;
import com.fastbee.ai.service.*;
import com.fastbee.ai.support.*;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.model.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.*;
import org.springframework.web.method.ControllerAdviceBean;
import reactor.core.publisher.Flux;
import static com.fastbee.ai.agent.TextAgentTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 使用真实 Spring 事务代理和内存替身验证提交次序。不打开数据源，不能替代两版 MySQL 并发实测。 */
class AiConversationTest {
    @EnableTransactionManagement(proxyTargetClass = true)
    @ComponentScan("com.fastbee.ai")
    static class Beans {}

    /** 记录事务边界，拒绝把调用模型的时间计入持锁区间。 */
    static class Transactions extends AbstractPlatformTransactionManager {
        int commits;
        int rollbacks;
        protected Object doGetTransaction() { return new Object(); }
        protected void doBegin(Object tx, TransactionDefinition def) {}
        protected void doCommit(DefaultTransactionStatus status) { commits++; }
        protected void doRollback(DefaultTransactionStatus status) { rollbacks++; }
    }

    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final Transactions transactions = new Transactions();
    private final AiChatSessionMapper sessions = mock(AiChatSessionMapper.class);
    private final AiChatMessageMapper messages = mock(AiChatMessageMapper.class);
    private final AiProviderMapper providers = mock(AiProviderMapper.class);
    private final AiModelMapper models = mock(AiModelMapper.class);
    private final AiChatRun sample = run("OPENAI", List.of());
    private final String id = sample.session();
    private final AiChatSendRequest next = new AiChatSendRequest(sample.request(), id, NEXT);
    private IAiChatSessionService service;

    @BeforeEach void start() {
        context.registerBean("transactionManager", Transactions.class, () -> transactions);
        context.registerBean(AiChatSessionMapper.class, () -> sessions);
        context.registerBean(AiChatMessageMapper.class, () -> messages);
        context.registerBean(AiProviderMapper.class, () -> providers);
        context.registerBean(AiModelMapper.class, () -> models);
        context.register(Beans.class);
        context.refresh();
        service = context.getBean(IAiChatSessionService.class);
    }

    @AfterEach void close() { context.close(); }

    @Test void scansControllersAdviceAndTransactionalServicesAndRegistersAllStatements() {
        var advice = ControllerAdviceBean.findAnnotatedBeans(context);
        assertEquals(1, advice.size());
        var controllers = context.getBeansWithAnnotation(org.springframework.web.bind.annotation.RestController.class);
        assertEquals(4, controllers.size());
        controllers.values().forEach(bean -> assertTrue(advice.getFirst().isApplicableToBeanType(bean.getClass())));
        assertFalse(advice.getFirst().isApplicableToBeanType(Object.class));
        assertNotNull(context.getBean(AiChatController.class));
        for (var type : List.of(IAiChatSessionService.class, IAiChatMessageService.class,
            IAiProviderService.class, IAiModelService.class)) assertTrue(AopUtils.isAopProxy(context.getBean(type)));
        assertFalse(AopUtils.isAopProxy(context.getBean(AiChatService.class)));
        var configuration = new org.apache.ibatis.session.Configuration();
        int count = 0;
        for (var type : List.of(AiProviderMapper.class, AiModelMapper.class, AiChatSessionMapper.class, AiChatMessageMapper.class)) {
            configuration.addMapper(type);
            for (var method : type.getDeclaredMethods()) {
                assertTrue(configuration.hasStatement(type.getName() + "." + method.getName()));
                count++;
            }
        }
        assertEquals(29, count);
    }

    @Test void previousCommitBeforeRequestOrWhileAcquiringLockIsVisibleToActualModel() {
        for (String scenario : List.of("before", "interleaved", "FAILED", "CANCELLED", "TIMEOUT", "UNKNOWN")) {
            reset(sessions, messages, providers, models);
            var committed = new AtomicBoolean(!scenario.equals("interleaved"));
            var snapshot = new AtomicReference<Boolean>();
            boolean previousSuccess = scenario.equals("before") || scenario.equals("interleaved");
            var previous = new AiChatSession(id, FIRST, previousSuccess ? "SUCCESS" : scenario, previousSuccess ? 1 : 2, null);
            when(sessions.lock(7, id)).thenAnswer(call -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                // 模拟等待锁时，上一请求刚写完两条消息并提交。普通读若抢先执行，会固定一个旧快照。
                committed.set(true);
                return previous;
            });
            when(messages.seen(7, next.requestId())).thenAnswer(call -> {
                snapshot.compareAndSet(null, committed.get());
                return 0;
            });
            when(models.active()).thenReturn(config());
            when(providers.provider(2)).thenReturn(sample.provider());
            when(messages.history(7, id)).thenAnswer(call ->
                Boolean.TRUE.equals(snapshot.get()) ? List.of(new AiChatTurn(FIRST, "已知频率")) : List.of());
            when(sessions.advance(7, id)).thenReturn(1);
            when(messages.answerId(7, next.requestId())).thenReturn(10L);
            int commits = transactions.commits;
            var turn = service.begin(7, next);
            assertEquals(previous.turnNo() + 1, turn.turn());
            var order = inOrder(sessions, messages, models, providers);
            order.verify(sessions).lock(7, id);
            order.verify(messages).seen(7, next.requestId());
            order.verify(models).active();
            order.verify(providers).provider(2);
            order.verify(messages).history(7, id);
            order.verify(sessions).advance(7, id);
            order.verify(messages).reserve(any());
            order.verify(messages).answerId(7, next.requestId());
            assertEquals(commits + 1, transactions.commits);
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            List<List<Msg>> calls = new ArrayList<>();
            var model = new Model() {
                public String getModelName() { return "offline"; }
                public Flux<ChatResponse> stream(List<Msg> input, List<ToolSchema> tools, GenerateOptions options) {
                    calls.add(input);
                    return Flux.just(part("120", "stop"));
                }
            };
            TextAgent.execute(turn, model).collectList().block(Duration.ofSeconds(10));
            assertEquals(1, calls.size());
            assertEquals(List.of(MsgRole.SYSTEM, MsgRole.USER, MsgRole.ASSISTANT, MsgRole.USER),
                calls.getFirst().stream().map(Msg::getRole).toList());
            assertEquals(List.of(TextAgent.PROMPT, FIRST, "已知频率", NEXT),
                calls.getFirst().stream().map(Msg::getTextContent).toList(), scenario);
        }
    }

    @Test void chosenModelAndProviderAreReservedForOneTurnWithoutReconfiguringDefault() {
        var chosen = new AiModel(8, 9, "custom", "Custom", 4096, 512, BigDecimal.ONE, BigDecimal.ONE, true, false);
        var provider = new AiProvider(9, "other", "Other", "OPENAI", "https://example.org/v1", true, "");
        when(models.model(8)).thenReturn(chosen);
        when(providers.provider(9)).thenReturn(provider);
        when(sessions.lock(7, id)).thenReturn(new AiChatSession(id, FIRST, "SUCCESS", 1, null));
        when(sessions.advance(7, id)).thenReturn(1);
        var prior = List.of(new AiChatTurn(FIRST, "已知频率"));
        when(messages.history(7, id)).thenReturn(prior);

        var run = service.begin(7, new AiChatSendRequest(sample.request(), id, NEXT, 8L));
        assertEquals(chosen, run.model());
        assertEquals(provider, run.provider());
        assertEquals(prior, run.history());
        verify(messages).reserve(argThat(row -> row.model().equals(chosen) && row.provider().equals(provider)));
        verify(models).model(8);
        verifyNoMoreInteractions(models);
        assertEquals(1, transactions.commits);
    }

    @Test void unavailableSelectionCannotFallBackOrReserveATurn() {
        var ask = new AiChatSendRequest(sample.request(), null, FIRST, 8L);
        var disabled = new AiModel(8, 9, "custom", "Custom", 4096, 512, BigDecimal.ONE, BigDecimal.ONE, false, false);
        var enabled = new AiModel(8, 9, "custom", "Custom", 4096, 512, BigDecimal.ONE, BigDecimal.ONE, true, false);
        when(models.model(8)).thenReturn(null, disabled, enabled);
        when(providers.provider(9)).thenReturn(new AiProvider(9, "other", "Other", "OPENAI", "https://example.org/v1", false, ""));
        for (var problem : List.of(AiProblem.MISSING, AiProblem.MISSING, AiProblem.DISABLED))
            assertSame(problem, assertThrows(AiProblem.class, () -> service.begin(7, ask)));
        verify(models, never()).active();
        verifyNoInteractions(sessions);
        verify(messages, never()).reserve(any());
        assertEquals(3, transactions.rollbacks);
    }

    @Test void runningDuplicateDeletedAndForeignRequestsRollBackBeforeGeneration() {
        var agent = mock(TextAgent.class);
        var stream = new com.fastbee.ai.service.impl.AiChatServiceImpl(service, agent,
            new com.fastbee.ai.config.AiChatProperties(1, 12, 5));
        when(sessions.lock(7, id)).thenReturn(new AiChatSession(id, FIRST, "RUNNING", 1, null))
            .thenReturn(new AiChatSession(id, FIRST, "SUCCESS", 1, null)).thenReturn(null);
        when(messages.seen(7, next.requestId())).thenReturn(1);
        for (var problem : List.of(AiProblem.BUSY, AiProblem.REPLAY, AiProblem.MISSING)) {
            assertSame(problem, assertThrows(AiProblem.class, () -> stream.open(7, Locale.CHINA, next)));
        }
        assertSame(AiProblem.MISSING, assertThrows(AiProblem.class, () -> stream.open(8, Locale.CHINA, next)));
        assertSame(AiProblem.REPLAY, assertThrows(AiProblem.class, () -> stream.open(7, Locale.CHINA,
            new AiChatSendRequest(next.requestId(), null, FIRST))));
        verifyNoInteractions(agent, models, providers);
        verify(messages, never()).reserve(any());
        assertEquals(5, transactions.rollbacks);
        assertEquals(0, transactions.commits);
    }

    @Test void oversizedLatestSuccessRefusesTheFollowUpBeforeReservingAnotherTurn() {
        when(sessions.lock(7, id)).thenReturn(new AiChatSession(id, FIRST, "SUCCESS", 1, null));
        when(models.active()).thenReturn(config());
        when(providers.provider(2)).thenReturn(sample.provider());
        when(messages.history(7, id)).thenReturn(List.of(new AiChatTurn(FIRST, "长".repeat(2000))));
        assertSame(AiProblem.LIMIT, assertThrows(AiProblem.class, () -> service.begin(7, next)));
        verify(sessions, never()).advance(7, id);
        verify(messages, never()).reserve(any());
        assertEquals(1, transactions.rollbacks);
    }

    @Test void duplicateInsertAndIncompleteFinishCannotCommit() {
        when(models.active()).thenReturn(config());
        when(providers.provider(2)).thenReturn(sample.provider());
        doThrow(new DuplicateKeyException("duplicate")).when(messages).reserve(any());
        assertSame(AiProblem.REPLAY, assertThrows(AiProblem.class,
            () -> service.begin(7, new AiChatSendRequest(sample.request(), null, FIRST))));
        verify(sessions).create(eq(7L), anyString(), eq(FIRST));
        when(sessions.finish(7, id, 1, "SUCCESS")).thenReturn(1);
        var result = new AiChatResult("SUCCESS", "部分", null, 10, null, null);
        when(messages.complete(7, id, 1, result)).thenReturn(1);
        assertSame(AiProblem.UNKNOWN, assertThrows(AiProblem.class, () -> service.finish(sample, result)));
        assertEquals(2, transactions.rollbacks);
        assertEquals(0, transactions.commits);
    }
}
