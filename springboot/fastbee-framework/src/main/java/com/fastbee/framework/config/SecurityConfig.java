package com.fastbee.framework.config;

import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.service.TokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 平台HTTP会话与菜单权限由Sa-Token提供，BCrypt密码保持兼容。 */
@Configuration
public class SecurityConfig implements WebMvcConfigurer {
    /** 复用SDK官方序列化器，保留LoginUser的类型和字段，不改变对外JSON结构。 */
    @Bean public cn.dev33.satoken.serializer.SaSerializerTemplate saSessionSerializer() {
        return new cn.dev33.satoken.serializer.impl.SaSerializerTemplateForJdkUseBase64();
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
