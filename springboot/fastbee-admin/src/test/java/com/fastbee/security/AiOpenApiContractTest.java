package com.fastbee.security;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.fastbee.ai.controller.AiChatController;
import com.fastbee.ai.service.*;
import com.fastbee.ai.support.AiExceptionHandler;
import com.fastbee.common.config.RuoYiConfig;
import com.fastbee.web.core.config.SwaggerConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.filters.OpenApiMethodFilter;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 仅装入 AI 控制器及现有 Springdoc 配置，在内存中生成文档，不启动应用或监听端口。 */
public class AiOpenApiContractTest {
    @EnableWebMvc
    @ComponentScan(basePackageClasses = AiChatController.class)
    @Import({SwaggerConfig.class, AiExceptionHandler.class, SpringDocConfiguration.class,
        SpringDocConfigProperties.class, SpringDocWebMvcConfiguration.class})
    static class Fixture {
        @Bean RuoYiConfig ruoyiConfig() {
            var config = new RuoYiConfig();
            config.setName("FastBee");
            config.setVersion("3.0.0");
            return config;
        }
        @Bean IAiProviderService providers() { return mock(IAiProviderService.class); }
        @Bean IAiModelService models() { return mock(IAiModelService.class); }
        @Bean IAiChatSessionService sessions() { return mock(IAiChatSessionService.class); }
        @Bean IAiChatMessageService messages() { return mock(IAiChatMessageService.class); }
        @Bean AiChatService chat() { return mock(AiChatService.class); }
    }

    private Set<String> names(JsonNode object) {
        Set<String> result = new HashSet<>();
        object.fieldNames().forEachRemaining(result::add);
        return result;
    }

    private Set<String> values(JsonNode array) {
        assertTrue(array.toString(), array.isArray());
        Set<String> result = new HashSet<>();
        array.forEach(item -> {
            assertTrue(item.isTextual());
            assertTrue(result.add(item.textValue()));
        });
        return result;
    }

    /** 同时校验生成文档的必填和可空规则。仅检查描述文本会漏掉实际类型差异。 */
    private void verifyFieldContracts(JsonNode doc) {
        assertTrue(doc.path("openapi").asText().startsWith("3.1."));
        var schemas = doc.at("/components/schemas");
        var paths = doc.path("paths");
        String schema = "/requestBody/content/application~1json/schema";
        for (var operation : List.of(paths.path("/ai/model").path("post"), paths.path("/ai/model/{id}").path("put"))) {
            assertEquals("#/components/schemas/AiModelRequest", operation.at(schema + "/$ref").asText());
        }
        var id = schemas.at("/AiModelRequest/properties/providerId");
        assertTrue(values(schemas.at("/AiModelRequest/required")).contains("providerId"));
        assertEquals(Set.of("integer", "string"), values(id.path("type")));
        assertEquals(1L, id.path("minimum").longValue());
        assertEquals(Long.MAX_VALUE, id.path("maximum").longValue());
        var decimal = java.util.regex.Pattern.compile(id.path("pattern").asText());
        for (String valid : List.of("1", "0001", "9007199254740993", Long.toString(Long.MAX_VALUE)))
            assertTrue(valid, decimal.matcher(valid).matches());
        for (String invalid : List.of("0", "-1", "1.5", "unknown", "9223372036854775808", "10000000000000000000"))
            assertFalse(invalid, decimal.matcher(invalid).matches());

        var chat = schemas.path("AiChatSendRequest");
        assertEquals(Set.of("requestId", "message"), values(chat.path("required")));
        assertEquals(Set.of("string", "null"), values(chat.at("/properties/sessionId/type")));
        assertEquals("uuid", chat.at("/properties/sessionId/format").asText());
        assertFalse("".matches(chat.at("/properties/sessionId/pattern").asText()));
        var selected = chat.at("/properties/modelId");
        assertEquals("string", selected.path("type").asText());
        assertTrue(selected.path("description").asText().contains("ai:model:list"));
        var positive = java.util.regex.Pattern.compile(selected.path("pattern").asText());
        for (String valid : List.of("1", "9007199254740993", Long.toString(Long.MAX_VALUE)))
            assertTrue(valid, positive.matcher(valid).matches());
        for (String invalid : List.of("0", "01", "-1", "1.5", "9223372036854775808"))
            assertFalse(invalid, positive.matcher(invalid).matches());
        var message = schemas.path("AiChatMessageVO");
        assertEquals(Set.of("string", "null"), values(message.at("/properties/errorCode/type")));
        for (String key : List.of("elapsedMs", "inputTokens", "outputTokens")) {
            assertEquals(key, Set.of("integer", "null"), values(message.at("/properties/" + key + "/type")));
        }

        var create = paths.path("/ai/provider").path("post").at(schema);
        var edit = paths.path("/ai/provider/{id}").path("put").at(schema);
        assertEquals("#/components/schemas/AiProviderRequest", edit.path("$ref").asText());
        assertEquals(edit.path("$ref"), create.at("/allOf/0/$ref"));
        assertEquals(Set.of("apiKey"), values(create.path("required")));
        assertEquals(Set.of("code", "name", "adapter", "endpoint", "enabled"),
            values(schemas.at("/AiProviderRequest/required")));
        var newKey = create.at("/properties/apiKey");
        assertEquals("string", newKey.path("type").asText());
        assertTrue(newKey.path("writeOnly").asBoolean());
        assertEquals(1, newKey.path("minLength").asInt());
        assertFalse(" ".matches(newKey.path("pattern").asText()));
        var existingKey = schemas.at("/AiProviderRequest/properties/apiKey");
        assertEquals(Set.of("string", "null"), values(existingKey.path("type")));
        assertEquals(0, existingKey.path("minLength").asInt());

        var params = paths.path("/ai/chatRecord/list").at("/get/parameters");
        var status = java.util.stream.StreamSupport.stream(params.spliterator(), false)
            .filter(p -> "status".equals(p.path("name").asText())).findFirst().orElseThrow();
        assertFalse(status.path("required").asBoolean());
        assertTrue(status.path("allowEmptyValue").asBoolean());
        assertEquals("", status.at("/schema/default").textValue());
        assertEquals(Set.of("", "RUNNING", "SUCCESS", "FAILED", "CANCELLED", "TIMEOUT", "UNKNOWN"),
            values(status.at("/schema/enum")));
    }

    @Test public void explicitOperationsMatchActualMvcAndPublicSchemas() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(Fixture.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            var bytes = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
            var doc = new ObjectMapper().readTree(bytes);
            Files.write(Path.of("target", "ai-openapi.json"), bytes);
            assertEquals("bearer", doc.at("/components/securitySchemes/Authorization/scheme").asText());
            var filter = context.getBean(OpenApiMethodFilter.class);
            assertFalse(filter.isMethodToInclude(Object.class.getMethod("toString")));
            var routes = context.getBean(RequestMappingHandlerMapping.class);
            Map<String, Integer> tags = new HashMap<>();
            Set<String> permissions = new HashSet<>();
            routes.getHandlerMethods().forEach((route, handler) -> {
                String path = route.getPatternValues().iterator().next();
                if (!path.startsWith("/ai/")) return;
                String method = route.getMethodsCondition().getMethods().iterator().next().name().toLowerCase(Locale.ROOT);
                var operation = doc.path("paths").path(path).path(method);
                assertTrue(path, filter.isMethodToInclude(handler.getMethod()));
                String permission = handler.getMethodAnnotation(SaCheckPermission.class).value()[0];
                assertTrue(permissions.add(permission));
                assertTrue(path, operation.path("description").asText().contains(permission));
                assertTrue(path, operation.at("/security/0/Authorization").isArray());
                assertTrue(path, operation.at("/responses/200/content/application~1json/schema").isObject());
                assertEquals(path, "#/components/schemas/AiResponse",
                    operation.at("/responses/403/content/application~1json/schema/$ref").asText());
                tags.merge(operation.at("/tags/0").asText(), 1, Integer::sum);
            });
            assertEquals(Map.of("厂商管理", 5, "模型管理", 5, "运行记录", 3, "物联网助手", 1), tags);
            int operations = 0;
            for (var entry : doc.path("paths")) operations += entry.size();
            assertEquals(14, operations);
            var stream = doc.path("paths").path("/ai/chat/send/stream").path("post");
            assertEquals("#/components/schemas/AiChatSendRequest",
                stream.at("/requestBody/content/application~1json/schema/$ref").asText());
            var headers = stream.path("parameters").toString();
            assertTrue(headers.contains("language") && headers.contains("X-Fastbee-AI-Protocol") && headers.contains("agui-v1"));
            var events = stream.at("/responses/200/content/text~1event-stream/schema");
            assertEquals("string", events.path("type").asText());
            assertTrue(events.toString().contains("RUN_ERROR") && events.toString().contains("RUN_FINISHED"));
            verifyFieldContracts(doc);
            var schemas = doc.at("/components/schemas");
            assertEquals(Set.of("requestId", "sessionId", "message", "modelId"), names(schemas.at("/AiChatSendRequest/properties")));
            assertTrue(schemas.at("/AiProviderRequest/properties/apiKey/writeOnly").asBoolean());
            assertEquals("string", schemas.at("/AiChatMessageVO/properties/messageId/type").asText());
            for (String key : names(schemas)) {
                if (!key.equals("AiProviderRequest")) assertFalse(schemas.get(key).toString().contains("apiKey"));
            }
            for (String hidden : List.of("credential", "SseEmitter", "JsonNode", "AiChatRun", "HttpServletResponse"))
                assertFalse(hidden, doc.toString().contains(hidden));
        }
    }
}
