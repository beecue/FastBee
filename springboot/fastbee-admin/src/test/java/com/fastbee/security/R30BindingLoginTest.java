package com.fastbee.security;

import com.fastbee.common.constant.HttpStatus;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.BindLoginBody;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.SocialUser;
import com.fastbee.iot.model.login.BindIdValue;
import com.fastbee.iot.service.ISocialUserService;
import com.fastbee.iot.service.impl.SocialLoginServiceImpl;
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

/** 在实际服务上区分预检与提交时刻，所有存储及登录依赖均为替身。 */
public class R30BindingLoginTest {
    private final SocialLoginServiceImpl service = new SocialLoginServiceImpl();
    private final RedisCache cache = mock(RedisCache.class);
    private final ISocialUserService social = mock(ISocialUserService.class);
    private final ISysUserService users = mock(ISysUserService.class);
    private final SysLoginService login = mock(SysLoginService.class);
    private final TokenService tokens = mock(TokenService.class);
    private final BindLoginBody input = new BindLoginBody();
    private static final String ID = "fixture-bind";
    private static final String KEY = SocialLoginServiceImpl.BIND_REDIS_KEY + ID;
    private final Locale previous = LocaleContextHolder.getLocale();
    private TestMessages messages;

    @Before
    public void setup() throws Exception {
        messages = new TestMessages();
        ReflectionTestUtils.setField(service, "redisCache", cache);
        ReflectionTestUtils.setField(service, "iSocialUserService", social);
        ReflectionTestUtils.setField(service, "iSysUserService", users);
        ReflectionTestUtils.setField(service, "sysLoginService", login);
        ReflectionTestUtils.setField(service, "tokenService", tokens);
        input.setBindId(ID);
        input.setUsername("fixture");
        input.setPassword("Fixture-30");
    }

    @After
    public void close() throws Exception {
        LocaleContextHolder.setLocale(previous);
        messages.close();
    }

    private void expired(Locale locale, String expected) throws Exception {
        LocaleContextHolder.setLocale(locale);
        when(cache.getCacheObject(KEY)).thenReturn(new BindIdValue(), (Object) null);
        AjaxResult check = service.checkBindId(ID);
        assertEquals(ID, check.get("msg"));
        assertFalse(check.containsKey("bindAccount"));
        AjaxResult result = service.bindLogin(input, locale.toLanguageTag());
        System.out.println("R30-JAVA " + locale.toLanguageTag() + " " + new ObjectMapper().writeValueAsString(result));
        assertEquals(HttpStatus.CONFLICT, result.get("code"));
        assertEquals(expected, result.get("msg"));
        assertFalse(result.containsKey("token"));
        verify(cache, times(2)).getCacheObject(KEY);
        verifyNoMoreInteractions(cache);
        verifyNoInteractions(social, users, login, tokens);
    }

    @Test
    public void expiredChinese() throws Exception {
        expired(Locale.SIMPLIFIED_CHINESE, "绑定请求已失效，请重新发起绑定或继续普通登录。");
    }

    @Test
    public void expiredEnglish() throws Exception {
        expired(Locale.US, "The link has expired. Start linking again or sign in normally.");
    }

    private void validBinding() {
        when(cache.getCacheObject(KEY)).thenReturn(new BindIdValue());
        when(social.selectSocialUserList(any())).thenReturn(List.of(new SocialUser()));
    }

    @Test
    public void missingAccountStillRejected() {
        validBinding();
        assertEquals(HttpStatus.USER_NO_EXIST, service.bindLogin(input, "zh-CN").get("code"));
        verifyNoInteractions(login, tokens);
        verify(social, never()).updateSocialUser(any());
        verify(cache, never()).deleteObject(anyString());
    }

    @Test
    public void successConsumesBindingOnce() {
        validBinding();
        SysUser user = new SysUser();
        user.setUserId(31L);
        user.setPassword(SecurityUtils.encryptPassword(input.getPassword()));
        when(users.selectUserByUserName("fixture")).thenReturn(user);
        when(login.login("fixture", input.getPassword(), null, null, "en-US")).thenReturn("synthetic");
        LoginUser session = mock(LoginUser.class);
        when(session.getUserId()).thenReturn(31L);
        when(tokens.getLoginUserByToken("synthetic")).thenReturn(session);
        assertEquals(200, service.bindLogin(input, "en-US").get("code"));
        verify(login).login("fixture", input.getPassword(), null, null, "en-US");
        verify(social).updateSocialUser(argThat(link -> Long.valueOf(31L).equals(link.getSysUserId())));
        verify(cache).deleteObject(KEY);
    }
}
