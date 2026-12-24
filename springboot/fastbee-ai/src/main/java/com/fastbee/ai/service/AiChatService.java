package com.fastbee.ai.service;

import com.fastbee.ai.domain.dto.AiChatSendRequest;
import java.util.Locale;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 物联网助手仅提供文本事件流。 */
public interface AiChatService {
    /** 按已验证的登录用户与语言创建流，限流或会话不可用时在建流前拒绝。 */
    SseEmitter open(long user, Locale locale, AiChatSendRequest ask);
}
