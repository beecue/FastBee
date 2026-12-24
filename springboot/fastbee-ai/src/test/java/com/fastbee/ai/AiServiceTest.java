package com.fastbee.ai;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.fastbee.ai.agent.*;
import com.fastbee.ai.domain.*;
import com.fastbee.ai.domain.dto.*;
import com.fastbee.ai.domain.vo.AiProviderVO;
import com.fastbee.ai.controller.*;
import com.fastbee.ai.service.impl.*;
import com.fastbee.ai.mapper.*;
import com.fastbee.ai.support.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static com.fastbee.ai.agent.TextAgentTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 配置、凭据、会话权限和控制器兼容性回归。 */
class AiServiceTest {
    private final AiProviderMapper providers = mock(AiProviderMapper.class);
    private final AiModelMapper models = mock(AiModelMapper.class);
    private final AiChatSessionMapper sessions = mock(AiChatSessionMapper.class);
    private final AiChatMessageMapper messages = mock(AiChatMessageMapper.class);
    private final AiChatSessionServiceImpl records = new AiChatSessionServiceImpl(providers, models, sessions, messages);
    private final AiChatMessageServiceImpl details = new AiChatMessageServiceImpl(messages);
    private final AiKeys keys = new AiKeys(Base64.getEncoder().encodeToString(new byte[32]));
    private final AiProviderServiceImpl providerService = new AiProviderServiceImpl(providers, models, keys);
    private final AiModelServiceImpl modelService = new AiModelServiceImpl(providers, models, keys);
    private final AiChatRun sample = run("OPENAI", List.of());
    private final ObjectMapper json = new ObjectMapper();

    @Test void keysProtectedRetainedAndBoundToEndpoint() throws Exception {
        String secret = "controlled-value", url = "https://example.org/v1";
        var provider = new AiProvider(2, "demo", "test", "OPENAI", url, true, keys.protect(secret, "OPENAI", url));
        assertEquals(secret, keys.open(provider));
        assertNotEquals(provider.credential(), keys.protect(secret, "OPENAI", url));
        assertFalse(provider.credential().contains(secret));
        String view = json.writeValueAsString(AiProviderVO.of(provider));
        assertFalse(view.contains(secret) || view.contains(provider.credential()));
        assertTrue(view.contains("\"configured\":true"));
        assertFalse(json.writeValueAsString(provider).contains(provider.credential()));
        assertFalse(json.writeValueAsString(new AiProviderRequest("demo","test","OPENAI",url,true,secret)).contains(secret));
        assertThrows(AiProblem.class, () -> new AiKeys("").open(provider));
        assertThrows(AiProblem.class, () -> keys.open(new AiProvider(2,"demo","test","OPENAI",url+"2",true,provider.credential())));
        when(providers.provider(2)).thenReturn(provider);
        providerService.save(2L, new AiProviderRequest("demo","test","OPENAI",url,true,""), 1);
        verify(providers).updateProvider(provider, 1L);
        assertThrows(AiProblem.class, () -> providerService.save(2L, new AiProviderRequest("demo","test","OPENAI",url+"2",true,""),1));
        assertThrows(AiProblem.class, () -> checkEndpoint("OPENAI","https://user@example.org"));
        assertThrows(AiProblem.class, () -> checkEndpoint("DASHSCOPE",url));
        assertThrows(AiProblem.class, () -> checkEndpoint("OPENAI","http://localhost"));
    }

    private void checkEndpoint(String adapter, String endpoint) {
        providerService.save(null, new AiProviderRequest("demo", "test", adapter, endpoint, true, "test"), 7);
    }

    @Test void onlyPublicFieldsAndDecimalIdsReachJsonIncludingStoredFailure() throws Exception {
        var request = json.readValue("{\"apiKey\":\"controlled-input\"}", AiProviderRequest.class);
        assertEquals("controlled-input", request.apiKey());
        assertFalse(json.writeValueAsString(request).contains("controlled-input"));
        long id = 9007199254740993L;
        var provider = new AiProvider(id, "demo", "test", "OPENAI", "https://example.org/v1", true, "private");
        when(providers.provider(id)).thenReturn(provider);
        var fields = json.valueToTree(providerService.get(id));
        assertTrue(fields.path("providerId").isTextual());
        assertEquals(Long.toString(id), fields.path("providerId").textValue());
        assertFalse(fields.has("credential") || fields.has("apiKey") || fields.toString().contains("private"));
        when(models.model(1)).thenReturn(config());
        var model = json.valueToTree(modelService.get(1));
        assertEquals("1", model.path("modelId").textValue());
        assertEquals("2", model.path("providerId").textValue());
        for (String state : List.of("SUCCESS", "TIMEOUT", "UNKNOWN", "CANCELLED", "FAILED")) {
            String error = "SUCCESS".equals(state) ? null : state;
            when(messages.detail(7, sample.session())).thenReturn(List.of(new AiChatMessage(id, 1, "assistant",
                "片段", "demo", "test", state, error, 100L, null, null, null)));
            var message = json.valueToTree(details.detail(7, sample.session()).getFirst());
            assertEquals(Long.toString(id), message.path("messageId").textValue());
            assertEquals(state, message.path("status").textValue());
            assertEquals(error, message.path("errorCode").textValue());
        }
    }

    @Test void providerProtectionAndDefaultSelection() {
        when(models.references(2)).thenReturn(1);
        assertThrows(AiProblem.class, () -> providerService.delete(2));
        verify(providers, never()).deleteProvider(anyLong());
        var p = sample.provider();
        var stored = new AiProvider(2,p.code(),p.name(),p.adapter(),p.endpoint(),true,keys.protect("test",p.adapter(),p.endpoint()));
        when(providers.provider(2)).thenReturn(stored);
        when(models.model(1)).thenReturn(config());
        modelService.save(1L,input(true,true),7);
        var order = inOrder(providers, models);
        order.verify(providers, atLeastOnce()).lockCatalog();
        order.verify(models).clearDefault(null,7);
        order.verify(models).updateModel(config(),7);
        providerService.save(2L, new AiProviderRequest(p.code(),p.name(),p.adapter(),p.endpoint(),false,""),7);
        verify(models).clearDefault(2L,7);
        assertThrows(AiProblem.class, () -> modelService.save(1L,input(false,true),7));
        when(providers.provider(2)).thenReturn(new AiProvider(2,p.code(),p.name(),p.adapter(),p.endpoint(),false,""));
        assertSame(AiProblem.DISABLED, assertThrows(AiProblem.class, () -> modelService.save(1L,input(true,true),7)));
    }

    private AiModelRequest input(boolean enabled, boolean primary) {
        AiModel m=config();
        return new AiModelRequest(m.providerId(),m.code(),m.name(),m.contextLength(),m.maxTokens(),
            m.temperature(),m.topP(),enabled,primary);
    }

    @Test void noDefaultOrUnavailableProviderDoesNotCreateSession() {
        AiChatSendRequest ask=new AiChatSendRequest(sample.request(),null,FIRST);
        assertSame(AiProblem.DEFAULT, assertThrows(AiProblem.class, () -> records.begin(7,ask)));
        when(models.active()).thenReturn(config());
        assertSame(AiProblem.DISABLED, assertThrows(AiProblem.class, () -> records.begin(7,ask)));
        verify(messages,never()).reserve(any());
        verify(sessions,never()).create(anyLong(),any(),any());
    }

    @Test void ownerChecksForEveryReadDeleteAndContinuation() throws Exception {
        String id = sample.session();
        when(sessions.count(7,"","")).thenReturn(1L);
        assertEquals(1,records.list(7,"","",1,15).total());
        assertEquals(0,records.list(8,"","",1,15).total());
        verify(sessions).list(8,"","",0,15);
        assertThrows(AiProblem.class, () -> details.detail(8,id));
        assertThrows(AiProblem.class, () -> records.delete(8,id));
        assertThrows(AiProblem.class, () -> records.begin(8,new AiChatSendRequest(sample.request(),id,NEXT)));
        verify(messages,never()).erase(anyLong(),any());
        verify(messages,never()).history(anyLong(),any());
        when(sessions.lock(7,id)).thenReturn(new AiChatSession(id,"test","SUCCESS",1,null)).thenReturn(null);
        when(sessions.hide(7,id)).thenReturn(1);
        records.delete(7,id);
        verify(messages).erase(7,id);
        assertThrows(AiProblem.class, () -> records.begin(7,new AiChatSendRequest(sample.request(),id,NEXT)));
        assertThrows(AiProblem.class, () -> details.detail(7,id));
        for (var mapper : List.of(AiChatSessionMapper.class, AiChatMessageMapper.class)) for (var m : mapper.getMethods()) {
            var select = m.getAnnotation(Select.class);
            if (select != null) assertTrue(select.value()[0].contains("user_id=#{user}"),m.getName());
        }
        String history = AiChatMessageMapper.class.getMethod("history",long.class,String.class).getAnnotation(Select.class).value()[0];
        assertTrue(history.contains("q.status='SUCCESS' AND a.status='SUCCESS'"));
    }

    @Test void requestAndSessionConcurrencyAreGuardedBeforeModelCall() throws Exception {
        var ask = new AiChatSendRequest(sample.request(),sample.session(),NEXT);
        when(sessions.lock(7, sample.session())).thenReturn(new AiChatSession(sample.session(), "demo", "SUCCESS", 1, null));
        when(messages.seen(7,ask.requestId())).thenReturn(1,0);
        assertSame(AiProblem.REPLAY,assertThrows(AiProblem.class, () -> records.begin(7,ask)));
        when(sessions.lock(7,sample.session())).thenReturn(new AiChatSession(sample.session(),"demo","RUNNING",2,null));
        assertSame(AiProblem.BUSY,assertThrows(AiProblem.class, () -> records.begin(7,ask)));
        verifyNoInteractions(providers, models);
        when(models.active()).thenReturn(config());
        when(providers.provider(2)).thenReturn(sample.provider());
        doThrow(new DuplicateKeyException("duplicate")).when(messages).reserve(any());
        assertSame(AiProblem.REPLAY,assertThrows(AiProblem.class, () -> records.begin(7,new AiChatSendRequest(sample.request(),null,FIRST))));
        assertNotNull(AiChatSessionServiceImpl.class.getMethod("begin",long.class,AiChatSendRequest.class).getAnnotation(Transactional.class));
        assertTrue(AiChatSessionMapper.class.getMethod("lock",long.class,String.class)
            .getAnnotation(Select.class).value()[0].endsWith("FOR UPDATE"));
    }

    @Test void concurrentDefaultChangesUseTheSameLockAndUniqueSlot() throws Exception {
        // 模拟事务持有数据库锁至提交，确认两个操作不会交错执行清除和设置。
        var lock = new Semaphore(1);
        var defaults = new AtomicInteger();
        var active = new AtomicInteger();
        when(providers.lockCatalog()).thenAnswer(invocation -> {
            assertTrue(lock.tryAcquire(3,TimeUnit.SECONDS));
            assertEquals(1,active.incrementAndGet());
            return List.of(2L);
        });
        var p=sample.provider();
        when(providers.provider(2)).thenReturn(new AiProvider(2,p.code(),p.name(),p.adapter(),p.endpoint(),true,
            keys.protect("test",p.adapter(),p.endpoint())));
        doAnswer(invocation -> {defaults.set(0);return null;}).when(models).clearDefault(isNull(),anyLong());
        doAnswer(invocation -> {
            assertEquals(1,defaults.incrementAndGet());
            active.decrementAndGet();
            lock.release();
            return null;
        }).when(models).addModel(any(),anyLong());
        try(var jobs=Executors.newVirtualThreadPerTaskExecutor()){
            var first=jobs.submit(() -> modelService.save(null,input(true,true),1));
            var second=jobs.submit(() -> modelService.save(null,input(true,true),2));
            first.get(5,TimeUnit.SECONDS);second.get(5,TimeUnit.SECONDS);
        }
        assertEquals(1,defaults.get());
        assertNotNull(AiModelServiceImpl.class.getMethod("save",Long.class,AiModelRequest.class,long.class)
            .getAnnotation(Transactional.class));
        assertTrue(AiProviderMapper.class.getMethod("lockCatalog").getAnnotation(Select.class).value()[0].endsWith("FOR UPDATE"));
    }

    @Test void requestsAllowOnlyWhitelistedFieldsAndEachRouteChecksPermission() throws Exception {
        var body=json.createObjectNode().put("requestId",sample.request()).put("message",FIRST);
        assertEquals(FIRST,AiChatSendRequest.parse(body).message());
        assertNull(AiChatSendRequest.parse(body).modelId());
        assertFalse(json.valueToTree(AiChatSendRequest.parse(body)).has("modelId"));
        for (long id : List.of(1L, 9007199254740993L, Long.MAX_VALUE)) {
            var selected = AiChatSendRequest.parse(body.deepCopy().put("modelId", Long.toString(id)));
            assertEquals(id, selected.modelId());
            assertEquals(Long.toString(id), json.valueToTree(selected).path("modelId").textValue());
        }
        for (String id : List.of("", "0", "01", "-1", "+1", "1.1", " 1", "１２", "9223372036854775808"))
            assertSame(AiProblem.INVALID, assertThrows(AiProblem.class,
                () -> AiChatSendRequest.parse(body.deepCopy().put("modelId", id))));
        for(String name:List.of("userId","tools","endpoint","system","providerId","role"))
            assertThrows(AiProblem.class,()->AiChatSendRequest.parse(body.deepCopy().put(name,"invalid")));
        assertThrows(AiProblem.class,()->AiChatSendRequest.parse(body.deepCopy().put("message"," ")));
        assertThrows(AiProblem.class,()->AiChatSendRequest.parse(body.deepCopy().put("sessionId","1")));
        Set<String> permissions=new HashSet<>();
        for(var type:List.of(AiProviderController.class, AiModelController.class, AiChatController.class, AiChatRecordController.class)){
            for(var m:type.getDeclaredMethods()){
                var post=m.getAnnotation(PostMapping.class);
                if (m.isAnnotationPresent(GetMapping.class) || post!=null || m.isAnnotationPresent(DeleteMapping.class)
                        || m.isAnnotationPresent(PutMapping.class)){
                    String perm=m.getAnnotation(SaCheckPermission.class).value()[0];
                    assertTrue(permissions.add(perm));
                    if (perm.equals("ai:chat:add")) {
                        assertEquals("/send/stream",post.value()[0]);
                        assertEquals("text/event-stream",post.produces()[0]);
                    }
                }
            }
        }
        assertEquals(14,permissions.size());
    }
}
