package com.fastbee.security;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.config.SaTokenConfig;
import cn.dev33.satoken.context.SaTokenContext;
import cn.dev33.satoken.context.SaTokenContextForThreadLocal;
import cn.dev33.satoken.context.SaTokenContextForThreadLocalStaff;
import cn.dev33.satoken.context.mock.SaStorageForMock;
import cn.dev33.satoken.context.model.SaRequest;
import cn.dev33.satoken.context.model.SaResponse;
import cn.dev33.satoken.dao.SaTokenDao;
import cn.dev33.satoken.dao.SaTokenDaoDefaultImpl;
import cn.dev33.satoken.stp.StpInterface;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import com.fastbee.framework.security.service.SessionPermissionService;
import com.fastbee.framework.web.service.BootstrapService;
import com.fastbee.system.mapper.SysUserMapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.UUID;
import static org.mockito.Mockito.*;

/** 纯进程内SDK夹具：内存DAO、模拟请求，不加载Boot配置，不连接Redis或网络。 */
final class TestSaToken {
    private static SaTokenDaoDefaultImpl dao;
    private static SaTokenConfig previousConfig;
    private static SaTokenDao previousDao;
    private static SaTokenContext previousContext;
    private static StpInterface previousPermissions;
    private static cn.dev33.satoken.serializer.SaSerializerTemplate previousSerializer;
    private TestSaToken() { }

    /** 普通账号沿用真实引导状态校验，仅替代数据库的状态读取。 */
    static void useOrdinaryAccount(Object... targets) {
        SysUserMapper users = mock(SysUserMapper.class);
        when(users.bootstrapState(anyLong())).thenReturn(new SysUserMapper.BootstrapState("N", null));
        BootstrapService bootstrap = new BootstrapService(users);
        for (Object target : targets) {
            ReflectionTestUtils.setField(target, "bootstrapService", bootstrap);
        }
    }

    static void start() {
        if (dao != null) return;
        previousConfig = SaManager.getConfig(); previousDao = SaManager.getSaTokenDao();
        previousContext = SaManager.getSaTokenContext(); previousPermissions = SaManager.getStpInterface();
        SaManager.setConfig(new SaTokenConfig().setTokenName("Authorization").setTokenPrefix("Bearer")
                .setIsShare(false).setIsReadBody(false).setIsReadCookie(false).setIsLog(false).setDataRefreshPeriod(-1));
        previousSerializer=SaManager.getSaSerializerTemplate();
        SaManager.setSaSerializerTemplate(new com.fastbee.framework.config.SecurityConfig().saSessionSerializer());
        dao = new SaTokenDaoDefaultImpl(); SaManager.setSaTokenDao(dao);
        SaManager.setSaTokenContext(new SaTokenContextForThreadLocal());
        SaManager.setStpInterface(new SessionPermissionService());
        SaTokenContextForThreadLocalStaff.setModelBox(mock(SaRequest.class), mock(SaResponse.class), new SaStorageForMock());
    }
    static String bind(LoginUser login) {
        start();
        String token = login.getToken() == null ? UUID.randomUUID().toString() : login.getToken();
        StpUtil.createLoginSession(login.getUserId(), new SaLoginParameter().setToken(token).setTimeout(3600).setIsShare(false));
        login.setToken(token); login.setExpireTime(System.currentTimeMillis() + 3600_000L);
        StpUtil.getStpLogic().getTokenSessionByToken(token, true).set(Constants.LOGIN_USER_KEY, login);
        StpUtil.getStpLogic().setTokenValueToStorage(token);
        return token;
    }
    static LoginUser find(String token) {
        if (StpUtil.getLoginIdByToken(token) == null) return null;
        var session = StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        return session == null ? null : (LoginUser) session.get(Constants.LOGIN_USER_KEY);
    }
    static void clear() {
        if (dao == null) return;
        SaTokenContextForThreadLocalStaff.clearModelBox(); dao.destroy(); dao = null;
        SaManager.setSaSerializerTemplate(previousSerializer);
        SaManager.setConfig(previousConfig); SaManager.setSaTokenDao(previousDao);
        SaManager.setSaTokenContext(previousContext); SaManager.setStpInterface(previousPermissions);
        var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) servlet.getRequest().removeAttribute(SecurityUtils.LOGIN_USER_ATTRIBUTE);
    }
    /** 仅为既有直接调用控制器的测试模拟MVC入口；真实调用生产权限拦截器。 */
    static BeanPostProcessor mvcControllers() {
        return new BeanPostProcessor() {
            @Override public Object postProcessAfterInitialization(Object bean, String name) {
                boolean annotated = bean.getClass().isAnnotationPresent(cn.dev33.satoken.annotation.SaCheckPermission.class) || java.util.Arrays.stream(bean.getClass().getMethods())
                        .anyMatch(m -> m.isAnnotationPresent(cn.dev33.satoken.annotation.SaCheckPermission.class));
                if (!annotated) return bean;
                ProxyFactory proxy = new ProxyFactory(bean); proxy.setProxyTargetClass(true);
                proxy.addAdvice((MethodInterceptor) invocation -> {
                    var interceptor = new SessionPermissionInterceptor();
                    var handler = new HandlerMethod(bean, invocation.getMethod());
                    var request = new MockHttpServletRequest(); var response = new MockHttpServletResponse();
                    interceptor.preHandle(request, response, handler);
                    try { return invocation.proceed(); }
                    finally { interceptor.afterCompletion(request, response, handler, null); }
                });
                return proxy.getProxy();
            }
        };
    }
}
