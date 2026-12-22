package com.fastbee.security;

import com.fastbee.common.constant.CacheConstants;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.data.controller.SocialLoginController;
import com.fastbee.data.controller.ToolController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.manager.AsyncManager;
import com.fastbee.framework.manager.factory.AsyncFactory;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.SocialUser;
import com.fastbee.iot.model.login.BindIdValue;
import com.fastbee.iot.service.ISocialUserService;
import com.fastbee.iot.service.IToolService;
import com.fastbee.iot.service.impl.SocialLoginServiceImpl;
import com.fastbee.iot.service.impl.ToolServiceImpl;
import com.fastbee.system.domain.SysUserRole;
import com.fastbee.system.mapper.SysUserMapper;
import com.fastbee.system.mapper.SysUserRoleMapper;
import com.fastbee.system.service.ISysConfigService;
import com.fastbee.system.service.ISysUserService;
import com.fastbee.system.service.impl.SysUserServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimerTask;
import java.util.UUID;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 真实注册和角色服务经 Spring 事务拦截器执行，只观察事务信号，不连接数据库。 */
@RunWith(Parameterized.class)
public class R41RegistrationWriteTest {
    enum Case {
        SAVE_FAILED(null), ROLE_EXCEPTION(null), FAILED_WITH_ID(17L), SAVE_EXCEPTION(null),
        MISSING_ID(null), ZERO_ID(0L), NEGATIVE_ID(-1L),
        DELETE_EXCEPTION(17L), BATCH_EXCEPTION(17L), SUCCESS(17L);

        final Long id;
        Case(Long id) { this.id = id; }

        boolean zeroRows() {
            return this == SAVE_FAILED || this == ROLE_EXCEPTION || this == FAILED_WITH_ID;
        }

        boolean invalidId() {
            return this == MISSING_ID || this == ZERO_ID || this == NEGATIVE_ID;
        }
    }

    @Parameterized.Parameters(name = "{index} binding={0} {1} {2}")
    public static List<Object[]> cases() {
        List<Object[]> rows = new ArrayList<>();
        for (boolean binding : List.of(false, true)) {
            for (Case scenario : Case.values()) {
                for (String language : List.of("zh-CN", "en-US")) {
                    rows.add(new Object[]{binding, scenario, language});
                }
            }
        }
        return rows;
    }

    private final boolean binding;
    private final Case scenario;
    private final String language;
    private final List<String> events = new ArrayList<>();
    private final ObjectMapper json = new ObjectMapper();
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final SysUserRoleMapper roles = mock(SysUserRoleMapper.class);
    private final RedisCache cache = mock(RedisCache.class);
    private final ISocialUserService links = mock(ISocialUserService.class);
    private final SysLoginService login = mock(SysLoginService.class);
    private final IllegalStateException failure = new IllegalStateException("controlled write failure");

    public R41RegistrationWriteTest(boolean binding, Case scenario, String language) {
        this.binding = binding;
        this.scenario = scenario;
        this.language = language;
    }

    // 每例只有一个外层事务。角色服务的 REQUIRED 参与该事务，异常应继续传给外层。
    private final AbstractPlatformTransactionManager transactions = new AbstractPlatformTransactionManager() {
        @Override protected Object doGetTransaction() { return this; }
        @Override protected boolean isExistingTransaction(Object tx) {
            return TransactionSynchronizationManager.isActualTransactionActive();
        }
        @Override protected void doBegin(Object tx, TransactionDefinition def) { events.add("begin"); }
        @Override protected void doSetRollbackOnly(DefaultTransactionStatus status) { events.add("rollbackOnly"); }
        @Override protected void doRollback(DefaultTransactionStatus status) { events.add("rollback"); }
        @Override protected void doCommit(DefaultTransactionStatus status) { events.add("commit"); }
    };

    private <T> T transactional(Object target, Class<T> contract) {
        var advice = new TransactionInterceptor();
        advice.setTransactionManager(transactions);
        advice.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(advice);
        proxy.addAdvice((MethodInterceptor) call -> {
            if ("insertUserAuth".equals(call.getMethod().getName())) {
                Object[] args = call.getArguments();
                events.add("authorize:" + args[0] + ":" + Arrays.toString((Long[]) args[1]));
                if (scenario == Case.ROLE_EXCEPTION) throw failure; // 原 R34 零行场景的抛错替身
            }
            Object value = call.proceed();
            if ("registerUser".equals(call.getMethod().getName())) {
                events.add("saved:" + value + ":" + ((SysUser) call.getArguments()[0]).getUserId());
            }
            return value;
        });
        return contract.cast(proxy.getProxy());
    }

    private void prepareWrites() {
        when(users.insertUser(any())).thenAnswer(call -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            SysUser user = call.getArgument(0);
            assertNull(user.getUserId());
            events.add("insert");
            if (scenario == Case.SAVE_EXCEPTION) throw failure;
            user.setUserId(scenario.id);
            return scenario.zeroRows() ? 0 : 1;
        });
        when(roles.deleteUserRoleByUserId(any())).thenAnswer(call -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            events.add("delete:" + call.getArgument(0, Long.class));
            if (scenario == Case.DELETE_EXCEPTION) throw failure;
            return 0;
        });
        when(roles.batchUserRole(any())).thenAnswer(call -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            List<SysUserRole> batch = call.getArgument(0);
            assertEquals(1, batch.size());
            events.add("batch:" + batch.get(0).getUserId() + ":" + batch.get(0).getRoleId());
            if (scenario == Case.BATCH_EXCEPTION) throw failure;
            return 1;
        });
    }

    private MvcResult register() throws Exception {
        var config = mock(ISysConfigService.class);
        when(config.selectConfigByKey("sys.account.registerUser")).thenReturn("true");
        when(config.selectCaptchaEnabled()).thenReturn(true);
        var system = new SysUserServiceImpl();
        setField(system, "userMapper", users);
        setField(system, "userRoleMapper", roles);
        var accounts = transactional(system, ISysUserService.class);
        var target = new ToolServiceImpl();
        setField(target, "configService", config);
        setField(target, "redisCache", cache);
        setField(target, "userService", accounts);
        setField(target, "userMapper", users);
        var service = transactional(target, IToolService.class);
        var ordinary = new ToolController();
        setField(ordinary, "toolService", service);
        var social = new SocialLoginServiceImpl();
        setField(social, "toolService", service);
        setField(social, "iSysConfigService", config);
        setField(social, "redisCache", cache);
        setField(social, "iSocialUserService", links);
        setField(social, "iSysUserService", accounts);
        setField(social, "sysLoginService", login);
        var linked = new SocialLoginController();
        setField(linked, "iSocialLoginService", social);
        var mvc = MockMvcBuilders.standaloneSetup(ordinary, linked)
                .addFilters(new SessionAuthenticationFilter(mock(TokenService.class), PermitAllUrlProperties::new))
                .setLocaleResolver(new I18nConfig().localeResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        String name = "demo'O{1}";
        String code = UUID.randomUUID().toString();
        String uuid = UUID.randomUUID().toString();
        String bindId = UUID.randomUUID().toString();
        String captchaKey = CacheConstants.CAPTCHA_CODE_KEY + uuid;
        String bindKey = SocialLoginServiceImpl.BIND_REDIS_KEY + bindId;
        var body = new HashMap<>(Map.of("username", name, "phonenumber", "10000000000",
                "password", UUID.randomUUID().toString().substring(0, 12), "code", code, "uuid", uuid));
        if (binding) body.put("bindId", bindId);
        when(cache.getCacheObject(captchaKey)).thenAnswer(call -> {
            events.add("captchaRead");
            return code;
        });
        when(cache.getCacheObject(bindKey)).thenAnswer(call -> {
            events.add("bindingRead");
            return new BindIdValue();
        });
        when(cache.deleteObject(anyString())).thenAnswer(call -> {
            String key = call.getArgument(0);
            assertTrue(captchaKey.equals(key) || bindKey.equals(key));
            events.add(captchaKey.equals(key) ? "captchaDelete" : "bindingDelete");
            return true;
        });
        when(links.selectSocialUserList(any())).thenAnswer(call -> {
            events.add("precheck");
            SocialUser link = new SocialUser();
            link.setSocialUserId(31L);
            return List.of(link);
        });
        when(users.selectUserByUserName(any())).thenAnswer(call -> {
            events.add("lookup");
            assertEquals(name, call.getArgument(0));
            SysUser account = new SysUser();
            account.setUserId(17L);
            account.setUserName(name);
            return account;
        });
        when(links.updateSocialUser(any())).thenAnswer(call -> {
            SocialUser link = call.getArgument(0);
            events.add("link:" + link.getSysUserId() + ":" + link.getSocialUserId() + ":" + link.getStatus());
            return 1;
        });
        when(login.redirectLogin(any(), any(), any())).thenAnswer(call -> {
            events.add("login");
            assertEquals(name, call.getArgument(0));
            assertEquals(language, call.getArgument(2));
            return UUID.randomUUID().toString();
        });
        return mvc.perform(post(binding ? "/auth/bind/register" : "/iot/tool/register")
                .header(Constants.LANGUAGE, language)
                .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body))).andReturn();
    }

    private List<String> expectedEvents() {
        List<String> expected = new ArrayList<>();
        if (binding) expected.addAll(List.of("bindingRead", "precheck"));
        expected.addAll(List.of("begin", "captchaRead", "captchaDelete", "insert"));
        if (scenario != Case.SAVE_EXCEPTION) {
            expected.add("saved:" + !scenario.zeroRows() + ":" + scenario.id);
            if (!scenario.zeroRows() && !scenario.invalidId()) {
                expected.addAll(List.of("authorize:17:[3]", "delete:17"));
                if (scenario != Case.DELETE_EXCEPTION) expected.add("batch:17:3");
                expected.add(scenario == Case.SUCCESS ? "successLog" : "rollbackOnly");
            }
        }
        expected.add(scenario == Case.SUCCESS || scenario.zeroRows() ? "commit" : "rollback");
        if (binding && scenario == Case.SUCCESS) {
            expected.addAll(List.of("lookup", "link:17:31:1", "bindingDelete", "login"));
        }
        return expected;
    }

    @Test
    public void registrationWriteAndTransaction() throws Exception {
        prepareWrites();
        boolean success = scenario == Case.SUCCESS;
        boolean english = "en-US".equals(language);
        String failed = english ? "Registration failed. Please contact your system administrator." : "注册失败,请联系系统管理人员";
        String logged = english ? "Registration is successful" : "注册成功";
        try (TestMessages ignored = new TestMessages();
             var async = mockStatic(AsyncManager.class);
             var factory = mockStatic(AsyncFactory.class, CALLS_REAL_METHODS)) {
            var manager = mock(AsyncManager.class);
            async.when(AsyncManager::me).thenReturn(manager);
            doAnswer(call -> {
                events.add("successLog");
                return null;
            }).when(manager).execute(any(TimerTask.class));

            MvcResult result = register();
            var response = result.getResponse();
            var reply = json.readTree(response.getContentAsByteArray());
            Exception exception = result.getResolvedException();
            String msg = reply.path("msg").asText();
            // 只记录已知业务文案、合成异常及调用顺序，排除请求、缓存键和登录数据。
            assertTrue(List.of("操作成功", failed, failure.getMessage()).contains(msg));
            System.out.println("R41-HTTP " + json.writeValueAsString(Map.of(
                    "binding", binding, "language", language, "scenario", scenario, "events", events,
                    "http", response.getStatus(), "code", reply.path("code").asInt(), "msg", msg,
                    "exception", exception == null ? "" : exception.getClass().getSimpleName())));
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(expectedEvents(), events);
            assertEquals(200, response.getStatus());
            assertEquals(success ? 200 : 500, reply.required("code").intValue());
            assertEquals(binding && success, reply.hasNonNull(Constants.TOKEN));
            assertEquals(binding && success ? 3 : 2, reply.size());
            if (success || scenario.zeroRows()) {
                assertNull(exception);
                assertEquals(success ? "操作成功" : failed, msg);
            } else if (scenario.invalidId()) {
                assertTrue(exception instanceof ServiceException);
                assertEquals(failed, exception.getMessage());
                assertEquals(failed, msg);
            } else {
                assertSame(failure, exception);
                assertEquals(failure.getMessage(), msg);
            }
            if (success) {
                factory.verify(() -> AsyncFactory.recordLogininfor("demo'O{1}", Constants.REGISTER, logged));
                factory.verifyNoMoreInteractions();
            } else {
                factory.verifyNoInteractions();
                verifyNoInteractions(manager, login);
                verify(users, never()).selectUserByUserName(any());
                verify(links, never()).updateSocialUser(any());
            }
            if (scenario.zeroRows() || scenario.invalidId() || scenario == Case.SAVE_EXCEPTION) {
                verifyNoInteractions(roles);
            }
        }
    }
}
