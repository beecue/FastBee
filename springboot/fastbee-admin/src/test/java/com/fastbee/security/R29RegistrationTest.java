package com.fastbee.security;

import com.fastbee.common.constant.HttpStatus;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.BindRegisterBody;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.iot.domain.SocialUser;
import com.fastbee.iot.model.RegisterUserInput;
import com.fastbee.iot.model.login.BindIdValue;
import com.fastbee.iot.service.ISocialUserService;
import com.fastbee.iot.service.IToolService;
import com.fastbee.iot.service.impl.SocialLoginServiceImpl;
import com.fastbee.system.service.ISysConfigService;
import com.fastbee.system.service.ISysUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Locale;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** 只实例化绑定注册服务，缓存、注册、用户和登录均使用进程内替身。 */
public class R29RegistrationTest {
    private final SocialLoginServiceImpl service = new SocialLoginServiceImpl();
    private final RedisCache cache = mock(RedisCache.class);
    private final ISysConfigService config = mock(ISysConfigService.class);
    private final ISocialUserService social = mock(ISocialUserService.class);
    private final IToolService registration = mock(IToolService.class);
    private final ISysUserService users = mock(ISysUserService.class);
    private final SysLoginService login = mock(SysLoginService.class);
    private static final String ID = "fixture-bind";
    private static final String KEY = SocialLoginServiceImpl.BIND_REDIS_KEY + ID;
    private final BindRegisterBody input = new BindRegisterBody();
    private TestMessages messages;
    private final Locale previous = LocaleContextHolder.getLocale();

    @Before
    public void init() throws Exception {
        messages = new TestMessages();
        ReflectionTestUtils.setField(service, "redisCache", cache);
        ReflectionTestUtils.setField(service, "iSysConfigService", config);
        ReflectionTestUtils.setField(service, "iSocialUserService", social);
        ReflectionTestUtils.setField(service, "toolService", registration);
        ReflectionTestUtils.setField(service, "iSysUserService", users);
        ReflectionTestUtils.setField(service, "sysLoginService", login);
        when(config.selectConfigByKey("sys.account.registerUser")).thenReturn("true");
        input.setBindId(ID);
        input.setUsername("fixture");
    }

    @After
    public void close() throws Exception {
        LocaleContextHolder.setLocale(previous);
        messages.close();
    }

    private AjaxResult reply(String kind, AjaxResult response) throws Exception {
        System.out.println("R29-JAVA " + kind + " " + new ObjectMapper().writeValueAsString(response));
        return response;
    }

    @Test
    public void originalCallbackShapes() throws Exception {
        when(cache.getCacheObject(KEY)).thenReturn(new BindIdValue(), (Object) null);
        AjaxResult valid = reply("valid", service.checkBindId(ID));
        assertEquals(200, valid.get("code"));
        assertEquals(ID, valid.get("msg"));
        assertFalse(valid.containsKey("bindAccount"));
        assertEquals(false, reply("invalid", service.checkBindId(ID)).get("bindAccount"));
        when(cache.getCacheObject(SocialLoginServiceImpl.LOGIN_ERROR_MSG_REDIS_KEY + "fixture"))
                .thenReturn("Fixture cancelled", (Object) null);
        assertEquals(500, reply("message", service.getErrorMsg("fixture")).get("code"));
        AjaxResult none = reply("empty", service.getErrorMsg("fixture"));
        assertEquals(HttpStatus.NO_MESSAGE_ALERT, none.get("code"));
        assertEquals("", none.get("msg"));
    }

    private void expired(Locale locale, String expected) throws Exception {
        LocaleContextHolder.setLocale(locale);
        when(cache.getCacheObject(KEY)).thenReturn(new BindIdValue(), (Object) null);
        assertEquals(ID, service.checkBindId(ID).get("msg"));
        AjaxResult result = reply("expired-" + locale.toLanguageTag(), service.bindRegister(input, locale.toLanguageTag()));
        assertEquals(HttpStatus.CONFLICT, result.get("code"));
        assertEquals(expected, result.get("msg"));
        assertFalse(result.containsKey("token"));
        verifyNoInteractions(social, registration, users, login);
        verify(cache, never()).deleteObject(anyString());
    }

    @Test
    public void expiredAfterCheckChinese() throws Exception {
        expired(Locale.SIMPLIFIED_CHINESE, "绑定请求已失效，请重新发起绑定或继续普通注册。");
    }

    @Test
    public void expiredAfterCheckEnglish() throws Exception {
        expired(Locale.US, "The link has expired. Start linking again or create a regular account.");
    }

    @Test
    public void disabledRegistrationStillStopsFirst() {
        when(config.selectConfigByKey("sys.account.registerUser")).thenReturn("false");
        assertEquals(500, service.bindRegister(input, "zh-CN").get("code"));
        verifyNoInteractions(cache, social, registration, users, login);
    }

    @Test
    public void registrationFailureDoesNotConsumeBinding() {
        when(cache.getCacheObject(KEY)).thenReturn(new BindIdValue());
        when(social.selectSocialUserList(any())).thenReturn(List.of(new SocialUser()));
        when(registration.register(any(RegisterUserInput.class))).thenReturn("Fixture rejected");
        assertEquals("Fixture rejected", service.bindRegister(input, "en-US").get("msg"));
        verifyNoInteractions(users, login);
        verify(social, never()).updateSocialUser(any());
        verify(cache, never()).deleteObject(anyString());
    }

    @Test
    public void validRegistrationLinksOnce() {
        when(cache.getCacheObject(KEY)).thenReturn(new BindIdValue());
        when(social.selectSocialUserList(any())).thenReturn(List.of(new SocialUser()));
        SysUser user = new SysUser();
        user.setUserId(17L);
        user.setUserName("fixture");
        when(users.selectUserByUserName("fixture")).thenReturn(user);
        assertEquals(200, service.bindRegister(input, "zh-CN").get("code"));
        verify(registration).register(any(RegisterUserInput.class));
        verify(social).updateSocialUser(argThat(link -> Long.valueOf(17L).equals(link.getSysUserId())));
        verify(cache).deleteObject(KEY);
    }
}
