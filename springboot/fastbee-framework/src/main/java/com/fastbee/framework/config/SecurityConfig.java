package com.fastbee.framework.config;

import cn.dev33.satoken.exception.SaTokenException;
import cn.dev33.satoken.serializer.SaSerializerTemplate;
import cn.dev33.satoken.serializer.impl.SaSerializerTemplateForJdkUseBase64;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.service.TokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ConfigurableObjectInputStream;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/** 平台HTTP会话与菜单权限由Sa-Token提供，BCrypt密码保持兼容。 */
@Configuration
public class SecurityConfig implements WebMvcConfigurer {
    /** 沿用 Sa-Token 的 JDK/Base64 格式，热重启后按当前应用的类型恢复登录会话。 */
    @Bean public SaSerializerTemplate saSessionSerializer() {
        return new SaSerializerTemplateForJdkUseBase64() {
            @Override
            public Object bytesToObject(byte[] bytes) {
                if (bytes == null) {
                    return null;
                }
                // DevTools 将 SDK 与业务类分开加载，使用 SDK 的加载器会导致 LoginUser 类型校验失败。
                try (var input = new ConfigurableObjectInputStream(
                        new ByteArrayInputStream(bytes), LoginUser.class.getClassLoader(), false)) {
                    return input.readObject();
                } catch (IOException | ClassNotFoundException ex) {
                    throw new SaTokenException(ex);
                }
            }
        };
    }

    @Bean public BCryptPasswordEncoder bCryptPasswordEncoder() { return new BCryptPasswordEncoder(); }
    @Bean public FilterRegistrationBean<CorsFilter> corsRegistration(CorsFilter filter) {
        FilterRegistrationBean<CorsFilter> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(-200);
        return bean;
    }
    @Bean public FilterRegistrationBean<SessionAuthenticationFilter> sessionAuthenticationRegistration(
            TokenService tokenService, ObjectProvider<PermitAllUrlProperties> urls) {
        FilterRegistrationBean<SessionAuthenticationFilter> bean = new FilterRegistrationBean<>(
                new SessionAuthenticationFilter(tokenService, urls::getObject));
        bean.setOrder(-100);
        return bean;
    }
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new com.fastbee.framework.interceptor.SessionPermissionInterceptor()).order(-100).addPathPatterns("/**");
    }
}
