package com.fastbee.security;

import com.fastbee.ai.controller.*;
import com.fastbee.ai.domain.AiChatMessage;
import com.fastbee.ai.domain.AiModel;
import com.fastbee.ai.domain.AiProvider;
import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.mapper.*;
import com.fastbee.ai.service.AiChatService;
import com.fastbee.ai.service.impl.*;
import com.fastbee.ai.support.AiExceptionHandler;
import com.fastbee.ai.support.AiKeys;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import com.fastbee.framework.config.ApplicationConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** 与生成的 OpenAPI 对照的真实 MVC 样本。登录身份、存储及生成流均为进程内替身。 */
public class AiRequestContractTest {
    private static final long ID = 9007199254740993L;
    private static final String SESSION = "10000000-0000-4000-8000-000000000001";
    private static final String REQUEST = "20000000-0000-4000-8000-000000000002";
    private static final String URL = "https://example.org/v1";
    private final AiProviderMapper providers = mock(AiProviderMapper.class);
    private final AiModelMapper models = mock(AiModelMapper.class);
    private final AiChatSessionMapper sessions = mock(AiChatSessionMapper.class);
    private final AiChatMessageMapper messages = mock(AiChatMessageMapper.class);
    private final AiChatService chat = mock(AiChatService.class);
    private final LoginUser login = new LoginUser();
    private ObjectMapper json;
    private MockMvc mvc;

    @Before public void setup() {
        var builder = Jackson2ObjectMapperBuilder.json();
        new ApplicationConfig().jacksonObjectMapperCustomization().customize(builder);
        json = builder.build();
        login.setUserId(7L);
        var keys = new AiKeys(Base64.getEncoder().encodeToString(new byte[32]));
        mvc = MockMvcBuilders.standaloneSetup(
            new AiProviderController(new AiProviderServiceImpl(providers, models, keys)),
            new AiModelController(new AiModelServiceImpl(providers, models, keys)),
            new AiChatRecordController(new AiChatSessionServiceImpl(providers, models, sessions, messages),
                new AiChatMessageServiceImpl(messages)), new AiChatController(chat))
            .setMessageConverters(new MappingJackson2HttpMessageConverter(json))
            .setControllerAdvice(new AiExceptionHandler()).build();
    }

    private JsonNode response(MockHttpServletRequestBuilder request) throws Exception {
        var result = mvc.perform(request.requestAttr(SecurityUtils.LOGIN_USER_ATTRIBUTE, login))
            .andReturn().getResponse();
        assertEquals(200, result.getStatus());
        assertTrue(MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(result.getContentType())));
        return json.readTree(result.getContentAsByteArray());
    }

    private JsonNode write(MockHttpServletRequestBuilder request, ObjectNode body) throws Exception {
        return response(request.accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(body)));
    }

    private void success(JsonNode result) { assertEquals(200, result.path("code").asInt()); }

    private void rejected(String code, JsonNode result) {
        assertEquals(500, result.path("code").asInt());
        assertEquals(code, result.path("errorCode").asText());
        assertFalse(result.has("data"));
    }

    @Test public void modelCreateAndUpdateBindDecimalAndNumericIdsWithoutLosingPrecision() throws Exception {
        when(providers.provider(ID)).thenReturn(new AiProvider(ID, "p", "demo", "OPENAI", URL, true, "stored"));
        when(providers.provider(Long.MAX_VALUE)).thenReturn(
            new AiProvider(Long.MAX_VALUE, "p", "demo", "OPENAI", URL, true, "stored"));
        when(models.model(1)).thenReturn(new AiModel(1, ID, "demo", "demo", 4096, 512,
            BigDecimal.ONE, BigDecimal.ONE, true, false));
        var input = json.createObjectNode().put("name", "demo").put("code", "demo").put("enabled", true)
            .put("defaultModel", false).put("contextLength", 4096).put("maxTokens", 512).put("temperature", 1).put("topP", 1);
        for (boolean create : List.of(true, false)) {
            for (boolean asText : List.of(true, false)) {
                if (asText) input.put("providerId", Long.toString(ID));
                else input.put("providerId", ID);
                success(write(create ? post("/ai/model") : put("/ai/model/1"), input));
            }
            success(write(create ? post("/ai/model") : put("/ai/model/1"), input.put("providerId", Long.toString(Long.MAX_VALUE))));
            rejected("INVALID", write(create ? post("/ai/model") : put("/ai/model/1"), input.putNull("providerId")));
            for (String invalid : List.of("0", "abc", "9223372036854775808")) {
                rejected("INVALID", write(create ? post("/ai/model") : put("/ai/model/1"), input.put("providerId", invalid)));
            }
        }
        verify(models, times(2)).addModel(argThat(m -> m.providerId() == ID), eq(7L));
        verify(models, times(2)).updateModel(argThat(m -> m.providerId() == ID), eq(7L));
        verify(models).addModel(argThat(m -> m.providerId() == Long.MAX_VALUE), eq(7L));
        verify(models).updateModel(argThat(m -> m.providerId() == Long.MAX_VALUE), eq(7L));
    }

    @Test public void keyIsRequiredOnCreateAndRetainedOnlyForAnUnchangedConfiguredProvider() throws Exception {
        var input = json.createObjectNode().put("code", "demo").put("name", "demo").put("adapter", "OPENAI")
            .put("endpoint", URL).put("enabled", true);
        var old = new AiProvider(2, "demo", "demo", "OPENAI", URL, true, "stored");
        when(providers.provider(2)).thenReturn(old);
        for (var body : List.of(input, input.deepCopy().putNull("apiKey"), input.deepCopy().put("apiKey", ""))) {
            rejected("KEY", write(post("/ai/provider"), body));
            success(write(put("/ai/provider/2"), body));
        }
        verify(providers, times(3)).updateProvider(old, 7L);
        rejected("KEY", write(put("/ai/provider/2"), input.deepCopy().put("endpoint", URL + "/other")));
        when(providers.provider(2)).thenReturn(new AiProvider(2, "demo", "demo", "OPENAI", URL, true, ""));
        rejected("KEY", write(put("/ai/provider/2"), input));
        verify(providers, never()).addProvider(any(), anyLong());
        var created = write(post("/ai/provider"), input.put("apiKey", "synthetic-only"));
        success(created);
        verify(providers).addProvider(argThat(p -> p.configured() && !p.credential().equals("synthetic-only")), eq(7L));
        when(providers.provider(2)).thenReturn(old);
        var view = response(get("/ai/provider/2").accept(MediaType.APPLICATION_JSON));
        success(view);
        assertTrue(view.at("/data/configured").asBoolean());
        for (var result : List.of(created, view)) {
            for (String forbidden : List.of("synthetic-only", "stored", "credential", "apiKey"))
                assertFalse(result.toString().contains(forbidden));
        }
    }

    private MockHttpServletRequestBuilder send(ObjectNode body) throws Exception {
        return post("/ai/chat/send/stream").header("X-Fastbee-AI-Protocol", "agui-v1")
            .requestAttr(SecurityUtils.LOGIN_USER_ATTRIBUTE, login)
            .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
    }

    @Test public void firstQuestionAcceptsMissingOrNullSessionButRejectsInvalidSession() throws Exception {
        var input = json.createObjectNode().put("requestId", REQUEST).put("message", "测试");
        when(chat.open(eq(7L), any(Locale.class), any())).thenAnswer(call -> {
            var emitter = new SseEmitter();
            emitter.complete();
            return emitter;
        });
        for (var body : List.of(input, input.deepCopy().putNull("sessionId"), input.deepCopy().put("sessionId", SESSION))) {
            var result = mvc.perform(send(body)).andReturn();
            assertTrue(result.getRequest().isAsyncStarted());
            result.getAsyncResult(3000);
        }
        rejected("INVALID", response(send(input.deepCopy().put("sessionId", ""))));
        rejected("INVALID", response(send(input.deepCopy().put("sessionId", 1))));
        verify(chat, times(2)).open(eq(7L), any(), eq(new AiChatSendRequest(REQUEST, null, "测试")));
        verify(chat).open(eq(7L), any(), eq(new AiChatSendRequest(REQUEST, SESSION, "测试")));
        verifyNoMoreInteractions(chat);
    }

    @Test public void choosingModelRequiresBothPermissionsAndAnExactDecimalString() throws Exception {
        var input = json.createObjectNode().put("requestId", REQUEST).put("message", "选模测试");
        var selected = input.deepCopy().put("modelId", Long.toString(ID));
        mvc = MockMvcBuilders.standaloneSetup(new AiChatController(chat))
            .addInterceptors(new SessionPermissionInterceptor())
            .setControllerAdvice(new AiExceptionHandler()).build();
        when(chat.open(eq(7L), any(Locale.class), any())).thenAnswer(call -> {
            var emitter = new SseEmitter();
            emitter.complete();
            return emitter;
        });
        try (var messages = mockStatic(MessageUtils.class)) {
            messages.when(() -> MessageUtils.message("security.forbidden")).thenReturn("无权访问");
            login.setPermissions(Set.of("ai:chat:add"));
            TestSaToken.bind(login);
            assertEquals(403, response(send(selected)).path("code").asInt());
            login.setPermissions(Set.of("ai:model:list"));
            assertEquals(403, response(send(selected)).path("code").asInt());
            verifyNoInteractions(chat);

            login.setPermissions(Set.of("ai:chat:add"));
            assertTrue(mvc.perform(send(input)).andReturn().getRequest().isAsyncStarted());
            login.setPermissions(Set.of("ai:chat:add", "ai:model:list"));
            rejected("INVALID", response(send(input.deepCopy().put("modelId", ID))));
            rejected("INVALID", response(send(input.deepCopy().putNull("modelId"))));
            assertTrue(mvc.perform(send(selected)).andReturn().getRequest().isAsyncStarted());
            verify(chat).open(eq(7L), any(), eq(new AiChatSendRequest(REQUEST, null, "选模测试")));
            verify(chat).open(eq(7L), any(), eq(new AiChatSendRequest(REQUEST, null, "选模测试", ID)));
            verifyNoMoreInteractions(chat);
        } finally {
            TestSaToken.clear();
        }
    }

    @Test public void messageDetailPreservesExplicitNullsAndRejectsInvisibleSessions() throws Exception {
        var row = new AiChatMessage(ID, 1, "assistant", "测试", "p", "m", "SUCCESS", null, null, null, null, null);
        when(messages.detail(7, SESSION)).thenReturn(List.of(row)).thenReturn(List.of());
        var view = response(get("/ai/chatRecord/" + SESSION).accept(MediaType.APPLICATION_JSON));
        success(view);
        assertEquals(Long.toString(ID), view.at("/data/0/messageId").textValue());
        for (String key : List.of("errorCode", "elapsedMs", "inputTokens", "outputTokens")) {
            assertTrue(key, view.at("/data/0/" + key).isNull());
        }
        rejected("MISSING", response(get("/ai/chatRecord/" + SESSION).accept(MediaType.APPLICATION_JSON)));
        rejected("INVALID", response(get("/ai/chatRecord/invalid").accept(MediaType.APPLICATION_JSON)));
    }

    @Test public void emptyAndOmittedStatusBothListAllSessions() throws Exception {
        String path = "/ai/chatRecord/list";
        success(response(get(path).accept(MediaType.APPLICATION_JSON)));
        for (String state : List.of("", "RUNNING", "SUCCESS", "FAILED", "TIMEOUT", "CANCELLED", "UNKNOWN")) {
            success(response(get(path).param("status", state).accept(MediaType.APPLICATION_JSON)));
        }
        rejected("INVALID", response(get(path).param("status", "DELETED").accept(MediaType.APPLICATION_JSON)));
        verify(sessions, times(2)).list(7, "", "", 0, 15);
        verify(sessions, times(8)).list(eq(7L), eq(""), anyString(), eq(0), eq(15));
    }
}
