package com.fastbee.framework.config;

import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.framework.interceptor.RequestLanguage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import java.util.Locale;

/** MVC与认证过滤器使用同一语言解析，不创建HTTP会话。 */
@Configuration
public class I18nConfig {
    @Bean public LocaleResolver localeResolver() {
        return new LocaleResolver() {
            @Override public Locale resolveLocale(HttpServletRequest request) {
                Object user = request.getAttribute(SecurityUtils.LOGIN_USER_ATTRIBUTE);
                return RequestLanguage.resolve(request, user instanceof LoginUser login ? login.getLanguage() : null);
            }
            @Override public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
                // 平台按每次请求解析语言，不将未经校验的输入写入Session。
            }
        };
    }
}
