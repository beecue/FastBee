package com.fastbee.framework.interceptor;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.interceptor.SaInterceptor;
import com.fastbee.framework.security.context.PermissionContextHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;

/** 菜单权限交给SDK检查，保留既有DataScope所需的本次操作权限。 */
public class SessionPermissionInterceptor extends SaInterceptor {
    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (handler instanceof HandlerMethod method) {
            SaCheckPermission permission = method.getMethodAnnotation(SaCheckPermission.class);
            if (permission != null) PermissionContextHolder.setContext(String.join(",", permission.value()));
        }
        try { return super.preHandle(request, response, handler); }
        catch (Exception e) { PermissionContextHolder.clearContext(); throw e; }
    }
    @Override public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        PermissionContextHolder.clearContext();
    }
}
