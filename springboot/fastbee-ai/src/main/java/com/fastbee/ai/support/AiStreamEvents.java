package com.fastbee.ai.support;

import com.fastbee.ai.agent.AiChatRun;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** AG-UI 文本事件序列化，只输出公开标识和各事件白名单字段。 */
public final class AiStreamEvents {
    private AiStreamEvents() {}

    /** 返回写入结果，断连时不重发，消息长整型标识始终转成字符串。 */
    public static boolean send(SseEmitter emitter, AiChatRun run, String type, Map<String, String> fields) {
        Map<String, String> event = new LinkedHashMap<>();
        event.put("type", type);
        event.put("threadId", run.session());
        event.put("runId", run.request());
        event.put("messageId", Long.toString(run.messageId()));
        event.putAll(fields);
        try {
            emitter.send(SseEmitter.event().data(event, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | RuntimeException ex) {
            return false;
        }
    }
}
