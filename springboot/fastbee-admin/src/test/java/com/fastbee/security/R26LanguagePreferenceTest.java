package com.fastbee.security;

import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.data.controller.translate.AppLanguageController;
import com.fastbee.data.controller.translate.AppPreferencesController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.system.domain.AppLanguage;
import com.fastbee.system.domain.AppPreferences;
import com.fastbee.system.service.IAppLanguageService;
import com.fastbee.system.service.IAppPreferencesService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** 用真实控制器序列化语言接口，验证保存与当前登录语言同步的顺序。 */
public class R26LanguagePreferenceTest {
    private final IAppLanguageService languages = mock(IAppLanguageService.class);
    private final IAppPreferencesService preferences = mock(IAppPreferencesService.class);
    private final TokenService tokens = mock(TokenService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final LoginUser login = new LoginUser(41L, 7L, "zh-CN", new SysUser(41L), Set.of());
    private MockMvc mvc;
    private TestMessages messages;

    @Before public void setup() throws Exception {
        messages = new TestMessages();
        login.getUser().setUserName("fixture");
        AppLanguageController language = new AppLanguageController();
        AppPreferencesController preference = new AppPreferencesController();
        RedisCache cache = mock(RedisCache.class);
        when(cache.getCacheObject(anyString())).thenReturn(login);
        ReflectionTestUtils.setField(language, "redisCache", cache);
        ReflectionTestUtils.setField(preference, "redisCache", cache);
        ReflectionTestUtils.setField(language, "appLanguageService", languages);
        ReflectionTestUtils.setField(preference, "appPreferencesService", preferences);
        ReflectionTestUtils.setField(preference, "tokenService", tokens);
        mvc = MockMvcBuilders.standaloneSetup(language, preference)
                .setLocaleResolver(new I18nConfig().localeResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @After public void cleanup() throws Exception {
        messages.close();
    }

    private JsonNode response(String id, MockHttpServletRequestBuilder request, String language) throws Exception {
        var res = mvc.perform(request.requestAttr(SecurityUtils.LOGIN_USER_ATTRIBUTE, login)
                .header("language", language).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)).andReturn().getResponse();
        JsonNode body = json.readTree(res.getContentAsByteArray());
        System.out.printf("LANGUAGE %s %s http=%d body=%s%n", id, language, res.getStatus(), body);
        assertEquals(200, res.getStatus());
        return body;
    }

    @Test public void languageRepliesUseNumericZeroAndCarryData() throws Exception {
        AppLanguage en = new AppLanguage();
        en.setId(7L);
        en.setLanguage("en-US");
        en.setCountry("US");
        en.setLangName("English");
        when(languages.selectAppLanguageById(7L)).thenReturn(en);
        when(languages.insertAppLanguage(any())).thenReturn(1);
        when(languages.updateAppLanguage(any())).thenReturn(1);
        when(languages.deleteAppLanguageByIds(any())).thenReturn(1);
        String body = json.writeValueAsString(en);
        JsonNode detail = response("F0275", get("/app/language/7"), "en-US");
        assertEquals(0, detail.get("code").intValue());
        assertEquals("English", detail.get("data").get("langName").asText());
        assertSaved(response("F0276", post("/app/language").content(body), "en-US"));
        assertSaved(response("F0277", put("/app/language").content(body), "en-US"));
        assertSaved(response("F0278", delete("/app/language/7"), "en-US"));
    }

    @Test public void publishOnlyAfterSuccessfulSave() throws Exception {
        when(preferences.addOrUpdate(any())).thenAnswer(invocation -> {
            AppPreferences value = invocation.getArgument(0);
            assertEquals("en-US", value.getLanguage());
            assertEquals("zh-CN", login.getLanguage());
            verifyNoInteractions(tokens);
            return 1;
        });
        assertSaved(response("F0279", post("/app/preferences/addOrUpdate").content("{\"language\":\"en-US\"}"), "en-US"));
        assertEquals("en-US", login.getLanguage());
        verify(tokens).setLoginUser(login);
    }

    @Test public void failureKeepsSessionAndReturnsLocalizedError() throws Exception {
        when(preferences.addOrUpdate(any())).thenThrow(new DataAccessResourceFailureException("internal fixture"));
        String last = null;
        for (String locale : new String[]{"zh-CN", "en-US"}) {
            JsonNode body = response("F0279-failed", post("/app/preferences/addOrUpdate")
                    .content("{\"language\":\"en-US\"}"), locale);
            assertEquals(500, body.get("code").asInt());
            String message = body.get("msg").asText();
            assertFalse(message.isBlank() || message.contains("internal fixture"));
            assertNotEquals(last, message);
            last = message;
            assertEquals("zh-CN", login.getLanguage());
            verifyNoInteractions(tokens);
        }
    }

    @Test public void retryResyncsAnUnchangedPreferenceAfterSessionFailure() throws Exception {
        when(preferences.addOrUpdate(any())).thenReturn(1, 0);
        doThrow(new IllegalStateException("controlled sync failure")).doNothing().when(tokens).setLoginUser(login);
        String value = "{\"language\":\"en\"}";
        JsonNode failed = response("F0279-sync-failed", post("/app/preferences/addOrUpdate").content(value), "en-US");
        assertEquals(500, failed.get("code").asInt());
        assertFalse(failed.get("msg").asText().contains("controlled sync failure"));
        assertEquals("zh-CN", login.getLanguage());
        JsonNode retry = response("F0279-unchanged", post("/app/preferences/addOrUpdate").content(value), "en-US");
        assertEquals(0, retry.get("code").asInt());
        assertEquals(0, retry.get("data").asInt());
        assertFalse(retry.get("msg").asText().isBlank());
        assertEquals("en-US", login.getLanguage());
        verify(preferences, times(2)).addOrUpdate(argThat(it -> "en-US".equals(it.getLanguage())));
        verify(tokens, times(2)).setLoginUser(login);
    }

    @Test public void unknownLanguageFallsBackToChinese() throws Exception {
        login.setLanguage("en-US");
        when(preferences.addOrUpdate(any())).thenReturn(1);
        assertSaved(response("F0279-fallback", post("/app/preferences/addOrUpdate")
                .content("{\"language\":\"unknown\"}"), "en-US"));
        verify(preferences).addOrUpdate(argThat(it -> "zh-CN".equals(it.getLanguage())));
        assertEquals("zh-CN", login.getLanguage());
    }

    @Test public void timeZoneDoesNotOverwriteSessionLanguage() throws Exception {
        when(preferences.addOrUpdate(any())).thenReturn(1);
        assertSaved(response("F0279-zone", post("/app/preferences/addOrUpdate")
                .content("{\"timeZone\":\"UTC\"}"), "zh-CN"));
        assertEquals("zh-CN", login.getLanguage());
        verifyNoInteractions(tokens);
    }

    private void assertSaved(JsonNode body) {
        assertTrue(body.get("code").isInt());
        assertEquals(0, body.get("code").intValue());
        assertEquals(1, body.get("data").intValue());
    }
}
