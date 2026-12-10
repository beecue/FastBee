package com.fastbee.security;

import cn.dev33.satoken.annotation.*;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.stp.StpUtil;
import com.alibaba.fastjson2.JSON;
import com.fastbee.common.core.domain.entity.SysRole;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.exception.user.UserPasswordNotMatchException;
import com.fastbee.common.exception.user.UserPasswordRetryLimitExceedException;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.interceptor.RequestLanguage;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import com.fastbee.framework.security.context.PermissionContextHolder;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.service.*;
import com.fastbee.system.service.ISysMenuService;
import com.fastbee.system.service.ISysUserService;
import com.fastbee.system.service.ISysConfigService;
import com.fastbee.web.controller.system.SysLoginController;
import com.fastbee.web.controller.system.SysLogoutController;
import org.junit.*;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class HttpSessionSecurityTest {
    private TestMessages messages;
    private TokenService tokens;
    private PermitAllUrlProperties urls;
    private SessionAuthenticationFilter filter;
    private java.util.Locale previous;
    @Before public void setup() throws Exception {
        messages=new TestMessages(); tokens=mock(TokenService.class); urls=new PermitAllUrlProperties();
        filter=new SessionAuthenticationFilter(tokens,()->urls); previous=LocaleContextHolder.getLocale();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }
    @After public void cleanup() throws Exception {
        TestSaToken.clear(); RequestContextHolder.resetRequestAttributes(); LocaleContextHolder.setLocale(previous); messages.close();
    }
    private MockHttpServletRequest request(String method,String path) {
        var request=new MockHttpServletRequest(method,path); request.setServletPath(path); return request;
    }
    private LoginUser login(Set<String> permissions) {
        SysUser user=new SysUser(42L); user.setUserName("owner"); user.setStatus("0"); user.setDelFlag("0");
        user.setPassword(SecurityUtils.encryptPassword("ChangedPassword!")); user.setRoles(new ArrayList<>());
        LoginUser login=new LoginUser(42L,1L,user,permissions); login.setNeedChangePwd(false); return login;
    }
    @Test public void unauthenticatedErrorsKeepHttp200AndBusiness401InBothLanguages() throws Exception {
        for(String language:new String[]{"zh-CN","en-US"}) {
            var req=request("GET","/getInfo"); req.addHeader("language",language); var response=new MockHttpServletResponse();
            FilterChain chain=mock(FilterChain.class); filter.doFilter(req,response,chain);
            assertEquals(200,response.getStatus()); var json=JSON.parseObject(response.getContentAsString()); assertEquals(401,json.getIntValue("code"));
            assertTrue(json.getString("msg"), language.startsWith("en") ? json.getString("msg").matches(".*[A-Za-z].*") : json.getString("msg").matches(".*[\u4e00-\u9fff].*"));
            verifyNoInteractions(chain);
        }
    }
    @Test public void invalidMissingAndShortLanguageTagsHaveBoundedSafeFallbacks() throws Exception {
        assertEquals(Locale.US,RequestLanguage.normalize("en")); assertEquals(Locale.US,RequestLanguage.normalize("en-US"));
        for(String value:Arrays.asList(null,"","null","undefined","zz","en--US","x".repeat(10000),"en_US","zh")) {
            assertEquals(Locale.SIMPLIFIED_CHINESE,RequestLanguage.normalize(value));
            var req=request("GET","/login"); if(value!=null)req.addHeader("language",value);
            filter.doFilter(req,new MockHttpServletResponse(),(r,s)->assertEquals(Locale.SIMPLIFIED_CHINESE,LocaleContextHolder.getLocale()));
        }
    }
    @Test public void localeRestoresOnNormalRejectedAndExceptionalPathsWithoutLeakingUserState() throws Exception {
        LocaleContextHolder.setLocale(Locale.JAPAN);
        var req=request("GET","/login"); req.addHeader("language","en-US");
        filter.doFilter(req,new MockHttpServletResponse(),(r,s)->assertEquals(Locale.US,LocaleContextHolder.getLocale()));
        assertEquals(Locale.JAPAN,LocaleContextHolder.getLocale());
        var failed=request("GET","/getInfo"); failed.addHeader("language","zh-CN"); filter.doFilter(failed,new MockHttpServletResponse(),mock(FilterChain.class));
        assertEquals(Locale.JAPAN,LocaleContextHolder.getLocale());
        var exceptional=request("GET","/login"); exceptional.addHeader("language","en-US");
        assertThrows(ServletException.class,()->filter.doFilter(exceptional,new MockHttpServletResponse(),(r,s)->{throw new ServletException("controlled");}));
        assertEquals(Locale.JAPAN,LocaleContextHolder.getLocale()); assertNull(exceptional.getAttribute(SecurityUtils.LOGIN_USER_ATTRIBUTE));
    }
    @Test public void callbacksRemainPostOnlyAndProtectedRoutesDoNotBecomeAnonymous() {
        for(String path:new String[]{"/iot/tool/mqtt/auth","/iot/tool/mqtt/authv5","/iot/tool/mqtt/webhook","/iot/tool/mqtt/webhookv5"}) {
            assertTrue(filter.isPublic(request("POST",path))); assertFalse(filter.isPublic(request("GET",path))); assertFalse(filter.isPublic(request("PUT",path)));
        }
        assertFalse(filter.isPublic(request("GET","/getInfo"))); assertFalse(filter.isPublic(request("GET","/v3/api-docs")));
        assertFalse(filter.isPublic(request("POST","/profile/file"))); assertTrue(filter.isPublic(request("GET","/profile/file")));
        urls.setUrls(List.of("/public/*")); assertTrue(filter.isPublic(request("GET","/public/sample")));
    }
    @Test public void passwordRestrictionAllowsOnlyExactMethodsAndRetainsRealHttp403() throws Exception {
        LoginUser login=login(Set.of()); login.setNeedChangePwd(true);
        when(tokens.getLoginUser(any())).thenReturn(login);
        for(String[] endpoint:new String[][]{{"GET","/getInfo"},{"GET","/getRouters"},{"GET","/system/user/profile"},{"PUT","/system/user/profile/updatePwd"},{"POST","/logout"}}) {
            var allowed=request(endpoint[0],endpoint[1]); FilterChain chain=mock(FilterChain.class);
            filter.doFilter(allowed,new MockHttpServletResponse(),chain); verify(chain).doFilter(eq(allowed),any());
            String wrong="GET".equals(endpoint[0])?"POST":"GET"; var denied=request(wrong,endpoint[1]); var response=new MockHttpServletResponse();
            filter.doFilter(denied,response,mock(FilterChain.class)); assertEquals(403,response.getStatus());
            assertTrue(JSON.parseObject(response.getContentAsString()).getBooleanValue("needChangePwd"));
        }
    }
    @Test public void permissionWildcardOrAndAdministratorRolesUseTheSdk() throws Exception {
        LoginUser login=login(Set.of("iot:device:*")); TestSaToken.bind(login);
        assertTrue(StpUtil.hasPermission("iot:device:list")); assertFalse(StpUtil.hasPermission("system:user:list"));
        var interceptor=new SessionPermissionInterceptor(); var req=request("GET","/sample"); var res=new MockHttpServletResponse();
        var handler=new HandlerMethod(new Sample(),Sample.class.getMethod("either"));
        assertTrue(interceptor.preHandle(req,res,handler)); assertEquals("missing,io"+"t:device:list",PermissionContextHolder.getContext());
        interceptor.afterCompletion(req,res,handler,null); assertNull(PermissionContextHolder.getContext());
        login.setPermissions(Set.of("*:*:*")); assertTrue(StpUtil.hasPermission("any:operation"));
        login.getUser().setUserId(1L); assertTrue(StpUtil.hasRole("any-role"));
    }
    @Test public void missingMenuPermissionFailsBeforeTheHandlerAndClearsDataScopeContext() throws Exception {
        TestSaToken.bind(login(Set.of("other"))); var interceptor=new SessionPermissionInterceptor();
        var handler=new HandlerMethod(new Sample(),Sample.class.getMethod("either"));
        assertThrows(NotPermissionException.class,()->interceptor.preHandle(request("GET","/sample"),new MockHttpServletResponse(),handler));
        assertNull(PermissionContextHolder.getContext());
    }
    @Test public void disabledRolesCannotSupplyPermissionsOrDataScope() {
        SysPermissionService permissions=new SysPermissionService(); ISysMenuService menus=mock(ISysMenuService.class);
        ReflectionTestUtils.setField(permissions,"menuService",menus);
        SysRole disabled=new SysRole(); disabled.setRoleId(5L); disabled.setStatus("1");
        SysRole active=new SysRole(); active.setRoleId(6L); active.setStatus("0");
        SysUser user=login(Set.of()).getUser(); user.setRoles(List.of(disabled,active));
        when(menus.selectMenuPermsByRoleId(6L)).thenReturn(Set.of("system:user:list"));
        assertEquals(Set.of("system:user:list"),permissions.getMenuPermission(user));
        assertEquals(Set.of("system:user:list"),active.getPermissions()); verify(menus,never()).selectMenuPermsByRoleId(5L);
    }
    @Test public void bcryptSuccessFailuresAndLockoutRetainTheExistingCounterContract() {
        SysPasswordService passwords=new SysPasswordService(); RedisCache cache=mock(RedisCache.class);
        ReflectionTestUtils.setField(passwords,"redisCache",cache); ReflectionTestUtils.setField(passwords,"maxRetryCount",5); ReflectionTestUtils.setField(passwords,"lockTime",10);
        SysUser user=login(Set.of()).getUser(); assertTrue(SecurityUtils.matchesPassword("ChangedPassword!",user.getPassword()));
        assertThrows(UserPasswordNotMatchException.class,()->passwords.validate(user,"WrongPassword!"));
        verify(cache).setCacheObject(eq("pwd_err_cnt:owner"),eq(1),eq(10),eq(TimeUnit.MINUTES));
        when(cache.getCacheObject("pwd_err_cnt:owner")).thenReturn(5);
        assertThrows(UserPasswordRetryLimitExceedException.class,()->passwords.validate(user,"ChangedPassword!"));
        when(cache.getCacheObject("pwd_err_cnt:owner")).thenReturn(0); when(cache.hasKey("pwd_err_cnt:owner")).thenReturn(true);
        passwords.validate(user,"ChangedPassword!"); verify(cache).deleteObject("pwd_err_cnt:owner");
    }
    @Test public void ordinaryLoginUsesExplicitPasswordValidationAndPreservesTokenResponse() {
        SysUser user=login(Set.of()).getUser(); ISysUserService users=mock(ISysUserService.class);
        when(users.selectUserByUserName("owner")).thenReturn(user);
        SysPermissionService permissions=mock(SysPermissionService.class); when(permissions.getMenuPermission(user)).thenReturn(Set.of("iot:device:list"));
        UserDetailsServiceImpl details=new UserDetailsServiceImpl(); ReflectionTestUtils.setField(details,"userService",users); ReflectionTestUtils.setField(details,"permissionService",permissions);
        SysPasswordService passwords=new SysPasswordService(); RedisCache cache=mock(RedisCache.class); ReflectionTestUtils.setField(passwords,"redisCache",cache);
        ReflectionTestUtils.setField(passwords,"maxRetryCount",5); ReflectionTestUtils.setField(passwords,"lockTime",10);
        SysLoginService service=new SysLoginService(); ReflectionTestUtils.setField(service,"userDetailsServiceImpl",details);
        ReflectionTestUtils.setField(service,"passwordService",passwords); ReflectionTestUtils.setField(service,"userService",users);
        ReflectionTestUtils.setField(service,"configService",mock(ISysConfigService.class)); ReflectionTestUtils.setField(service,"tokenService",tokens);
        when(tokens.createToken(any())).thenReturn("opaque-platform-token");
        assertEquals("opaque-platform-token",service.login("owner","ChangedPassword!",null,null,"en-US"));
        verify(tokens).createToken(argThat(u->"en-US".equals(u.getLanguage())&&u.getPermissions().contains("iot:device:list")));
        assertThrows(UserPasswordNotMatchException.class,()->service.login("owner","WrongPassword!",null,null,"en-US"));
        verify(tokens,times(1)).createToken(any());
    }
    @Test public void explicitLogoutEndpointRevokesTheSessionAndKeepsResponseSemantics() {
        SysLogoutController controller=new SysLogoutController(); ReflectionTestUtils.setField(controller,"tokenService",tokens);
        LoginUser login=login(Set.of()); login.setToken("one-session"); var req=request("POST","/logout"); when(tokens.getLoginUser(req)).thenReturn(login);
        assertEquals(200,controller.logout(req).get("code")); verify(tokens).delLoginUser("one-session");
    }
    @Test public void roleValidationMessagesUseTheSameChineseAndEnglishRequestLocale() {
        var validator=new org.springframework.validation.beanvalidation.LocalValidatorFactoryBean();
        validator.setValidationMessageSource(com.fastbee.common.utils.spring.SpringUtils.getBean("messageSource"));
        validator.afterPropertiesSet();
        try {
            for(Locale locale:List.of(Locale.SIMPLIFIED_CHINESE,Locale.US)) {
                LocaleContextHolder.setLocale(locale);
                var violations=validator.validate(new SysRole()); assertEquals(3,violations.size());
                for(var violation:violations) {
                    String message=violation.getMessage();
                    assertFalse(message,message.startsWith("{"));
                    assertTrue(message,locale.equals(Locale.US)?message.matches(".*[A-Za-z].*"):message.matches(".*[\\u4e00-\\u9fff].*"));
                }
            }
        } finally { validator.close(); }
    }
    @Test public void concurrentAuthenticationFailuresKeepTheirOwnLanguageAndRestoreBothThreads() throws Exception {
        var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
        var ready=new java.util.concurrent.CyclicBarrier(2);
        try {
            List<java.util.concurrent.Future<Boolean>> results=new ArrayList<>();
            for(String language:List.of("zh-CN","en-US")) results.add(executor.submit(()->{
                LocaleContextHolder.setLocale(Locale.JAPAN);
                try {
                    ready.await(3,TimeUnit.SECONDS);
                    var req=request("GET","/getInfo"); req.addHeader("language",language); var res=new MockHttpServletResponse();
                    filter.doFilter(req,res,mock(FilterChain.class));
                    String message=JSON.parseObject(res.getContentAsString()).getString("msg");
                    return Locale.JAPAN.equals(LocaleContextHolder.getLocale())
                            && (language.startsWith("en")?message.matches(".*[A-Za-z].*"):message.matches(".*[\\u4e00-\\u9fff].*"));
                } finally { LocaleContextHolder.resetLocaleContext(); }
            }));
            for(var result:results) assertTrue(result.get(5,TimeUnit.SECONDS));
        } finally { executor.shutdownNow(); }
    }
    @Test public void captchaExpiredIncorrectAndSuccessfulPathsKeepTheExistingOneTimeCacheContract() {
        SysLoginService service=new SysLoginService(); RedisCache cache=mock(RedisCache.class);
        ISysConfigService config=mock(ISysConfigService.class); when(config.selectCaptchaEnabled()).thenReturn(true);
        ReflectionTestUtils.setField(service,"configService",config); ReflectionTestUtils.setField(service,"redisCache",cache);
        assertThrows(com.fastbee.common.exception.user.CaptchaExpireException.class,()->service.validateCaptcha("owner","x","id"));
        when(cache.getCacheObject("captcha_codes:id")).thenReturn("AbC");
        assertThrows(com.fastbee.common.exception.user.CaptchaException.class,()->service.validateCaptcha("owner","wrong","id"));
        service.validateCaptcha("owner","abc","id"); verify(cache,times(2)).deleteObject("captcha_codes:id");
    }
    @Test public void allExistingDepartmentDataScopeModesKeepTheirSqlRestrictions() {
        String permission="system:user:list";
        for(String mode:List.of("1","2","3","4","5")) {
            var user=new SysUser(42L); user.setDeptId(100L); SysRole role=new SysRole(); role.setRoleId(6L);
            role.setStatus("0"); role.setDataScope(mode); role.setPermissions(Set.of(permission)); user.setRoles(List.of(role));
            var query=new com.fastbee.common.core.domain.BaseEntity(); var point=mock(org.aspectj.lang.JoinPoint.class);
            when(point.getArgs()).thenReturn(new Object[]{query});
            com.fastbee.framework.aspectj.DataScopeAspect.dataScopeFilter(point,user,"d","u",permission);
            String sql=String.valueOf(query.getParams().getOrDefault("dataScope",""));
            switch(mode) {
                case "1" -> assertEquals("",sql);
                case "2" -> assertTrue(sql,sql.contains("sys_role_dept")&&sql.contains("role_id = 6"));
                case "3" -> assertTrue(sql,sql.contains("d.dept_id = 100"));
                case "4" -> assertTrue(sql,sql.contains("find_in_set( 100 , ancestors )"));
                case "5" -> assertTrue(sql,sql.contains("u.user_id = 42"));
            }
        }
    }
    @Test public void permissionAndDefaultPasswordErrorsReturnExactLocalized403Messages() throws Exception {
        var errors=new com.fastbee.framework.web.exception.GlobalExceptionHandler();
        for(Locale locale:List.of(Locale.SIMPLIFIED_CHINESE,Locale.US)) {
            LocaleContextHolder.setLocale(locale);
            var result=errors.handlePermission(new NotPermissionException("missing"));
            assertEquals(403,result.get("code"));
            assertEquals(locale.equals(Locale.US)?"Permission denied. Contact your administrator.":"没有权限，请联系管理员授权",result.get("msg"));
            LoginUser login=login(Set.of()); login.setNeedChangePwd(true); when(tokens.getLoginUser(any())).thenReturn(login);
            var req=request("POST","/iot/script/validate"); req.addHeader("language",locale.toLanguageTag());
            var response=new MockHttpServletResponse(); filter.doFilter(req,response,mock(FilterChain.class));
            var json=JSON.parseObject(response.getContentAsString()); assertEquals(403,response.getStatus()); assertEquals(403,json.getIntValue("code"));
            assertTrue(json.getBooleanValue("needChangePwd"));
            assertEquals(locale.equals(Locale.US)?"Change the factory default password first.":"请先修改出厂默认密码",json.getString("msg"));
        }
    }
    public static class Sample {
        @SaCheckPermission(value={"missing","iot:device:list"},mode=SaMode.OR) public void either() { }
    }
}
