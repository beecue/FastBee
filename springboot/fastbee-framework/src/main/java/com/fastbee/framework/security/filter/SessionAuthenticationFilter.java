package com.fastbee.framework.security.filter;

import com.alibaba.fastjson2.JSON;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.PasswordPolicy;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.common.utils.ServletUtils;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.framework.interceptor.RequestLanguage;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.function.Supplier;

/** 认证失败也先确定语言；所有返回与异常路径都恢复线程原语言。 */
public class SessionAuthenticationFilter extends OncePerRequestFilter {
    private final TokenService tokenService;
    private final Supplier<PermitAllUrlProperties> permitAllUrl;
    private final AntPathMatcher matcher = new AntPathMatcher();
    public SessionAuthenticationFilter(TokenService tokenService, Supplier<PermitAllUrlProperties> permitAllUrl) {
        this.tokenService = tokenService;
        this.permitAllUrl = permitAllUrl;
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        try {
            LocaleContextHolder.setLocale(RequestLanguage.resolve(request, null));
            LoginUser loginUser = tokenService.getLoginUser(request);
            if (loginUser != null) {
                request.setAttribute(SecurityUtils.LOGIN_USER_ATTRIBUTE, loginUser);
                LocaleContextHolder.setLocale(RequestLanguage.resolve(request, loginUser.getLanguage()));
                Boolean previousPasswordState = loginUser.getNeedChangePwd();
                boolean required = PasswordPolicy.requiresChange(loginUser);
                if (!java.util.Objects.equals(previousPasswordState, loginUser.getNeedChangePwd())) tokenService.setLoginUser(loginUser);
                if (required && !PasswordPolicy.allowedWhileChanging(request.getMethod(), path(request))) {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    AjaxResult result = AjaxResult.error(403, MessageUtils.message("security.password.change.required"));
                    result.put("needChangePwd", true);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(JSON.toJSONString(result));
                    return;
                }
                tokenService.verifyToken(loginUser);
            }
            response.setHeader("X-Frame-Options", "SAMEORIGIN");
            response.setHeader("X-Content-Type-Options", "nosniff");
            if (loginUser == null && !isPublic(request)) {
                ServletUtils.renderString(response, JSON.toJSONString(AjaxResult.error(401, MessageUtils.message("user.not.login"))));
                return;
            }
            chain.doFilter(request, response);
        } finally {
            request.removeAttribute(SecurityUtils.LOGIN_USER_ATTRIBUTE);
            LocaleContextHolder.setLocaleContext(previous);
        }
    }
    private String path(HttpServletRequest request) {
        String path = request.getServletPath();
        return path == null || path.isEmpty() ? request.getRequestURI().substring(request.getContextPath().length()) : path;
    }
    /** 沿用旧链的路径及HTTP方法限定，回调仍必须在控制器验证独立密钥。 */
    public boolean isPublic(HttpServletRequest request) {
        String path = path(request);
        for (String pattern : permitAllUrl.get().getUrls()) if (matcher.match(pattern, path)) return true;
        String[] any = {"/login", "/register", "/captchaImage", "/logout", "/iot/tool/register", "/iot/tool/ntp", "/iot/tool/download",
                "/auth/**/**", "/wechat/mobileLogin", "/wechat/miniLogin", "/wechat/wxBind/callback", "/zlmhook/**",
                "/goview/sys/login", "/goview/project/getData", "/app/language/list", "/swagger-ui.html",
                "/swagger-resources/**", "/webjars/**", "/druid/**"};
        for (String pattern : any) if (matcher.match(pattern, path)) return true;
        if ("POST".equals(request.getMethod())) {
            for (String p : new String[]{"/iot/tool/mqtt/auth", "/iot/tool/mqtt/authv5", "/iot/tool/mqtt/webhook", "/iot/tool/mqtt/webhookv5"}) if (p.equals(path)) return true;
        }
        if ("GET".equals(request.getMethod())) {
            for (String p : new String[]{"/", "/*.html", "/**/*.html", "/**/*.css", "/**/*.js", "/profile/**", "/v3/api-docs/swagger-config", "/swagger-ui/**"}) if (matcher.match(p, path)) return true;
        }
        return false;
    }
}
