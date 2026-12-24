package com.fastbee.ai.support;

import cn.dev33.satoken.exception.NotLoginException;
import com.fastbee.ai.controller.AiChatController;
import cn.dev33.satoken.exception.NotPermissionException;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.utils.MessageUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 只处理 AI 控制器的建流前异常，流内错误由 SSE 发出。 */
@RestControllerAdvice(basePackageClasses = AiChatController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AiExceptionHandler {
    /** 返回固定错误码及当前语言的提示，禁止传递数据库或供应商异常。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<AjaxResult> handle(Exception ex) {
        // 不把原始请求、凭据、数据库参数或上游异常交给通用异常日志。
        AjaxResult response;
        if (ex instanceof NotLoginException) response = AjaxResult.error(401, MessageUtils.message("user.not.login"));
        else if (ex instanceof NotPermissionException) response = AjaxResult.error(403, MessageUtils.message("security.forbidden"));
        else {
            AiProblem problem = switch (ex) {
                case AiProblem p -> p;
                case DuplicateKeyException ignored -> AiProblem.CONFLICT;
                case HttpMessageNotReadableException ignored -> AiProblem.INVALID;
                case MethodArgumentTypeMismatchException ignored -> AiProblem.INVALID;
                case ServletRequestBindingException ignored -> AiProblem.INVALID;
                default -> AiProblem.STORAGE;
            };
            response = AjaxResult.error(problem.text());
            response.put("errorCode", problem.code);
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(response);
    }
}
