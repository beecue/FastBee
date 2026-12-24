package com.fastbee.ai.support;

import java.util.Locale;
import org.springframework.context.i18n.LocaleContextHolder;

/** 只对外提供固定文案，不传递 SDK、SQL 或解析器异常。 */
public final class AiProblem extends RuntimeException {
    /** 客户端只依赖固定错误码，禁止根据异常文案推断状态。 */
    public final String code;

    /** 识别传输层及 SDK 包装的异常类型。仅向上层传递脱敏后的业务错误。 */
    public static AiProblem from(Throwable cause) {
        for (int depth = 0; cause != null && depth < 16; depth++, cause = cause.getCause()) {
            if (cause instanceof AiProblem known) return known;
            if (cause instanceof java.util.concurrent.TimeoutException
                || cause instanceof java.net.http.HttpTimeoutException
                || cause instanceof java.net.SocketTimeoutException) return TIMEOUT;
            if (cause instanceof java.util.concurrent.CancellationException) return CANCELLED;
        }
        return FAILED;
    }

    private final String zh;
    private final String en;

    AiProblem(String code, String zh, String en) {
        super(code, null, false, false);
        this.code = code;
        this.zh = zh;
        this.en = en;
    }
    /** 根据建流时捕获的语言返回固定提示。 */
    public String text(Locale locale) { return "en".equals(locale.getLanguage()) ? en : zh; }
    String text() { return text(LocaleContextHolder.getLocale()); }

    public static final AiProblem INVALID = new AiProblem("INVALID", "请检查请求参数和模型配置", "Check the request and model settings");
    public static final AiProblem KEY = new AiProblem("KEY", "请检查服务端 AI 主密钥和厂商密钥", "Check the server AI master key and provider key");
    public static final AiProblem MISSING = new AiProblem("MISSING", "记录不存在或不可访问", "Record unavailable");
    public static final AiProblem CONFLICT = new AiProblem("CONFLICT", "标识已使用或配置已被其他人修改", "Duplicate code or concurrent change");
    public static final AiProblem REFERENCED = new AiProblem("REFERENCED", "请先删除该厂商下的模型", "Remove the provider's models first");
    public static final AiProblem BUSY = new AiProblem("BUSY", "此会话正在生成回答，请稍后再试", "This conversation is busy");
    public static final AiProblem RATE = new AiProblem("RATE", "请求过于频繁，请稍后再试", "Too many requests. Try again later");
    public static final AiProblem REPLAY = new AiProblem("REPLAY", "请求已受理，请查看原会话", "Request already received. Check the conversation");
    public static final AiProblem DEFAULT = new AiProblem("NO_DEFAULT", "请联系管理员配置已启用的默认聊天模型", "Ask an administrator to enable a default chat model");
    public static final AiProblem DISABLED = new AiProblem("DISABLED", "模型厂商未启用", "Model provider is disabled");
    public static final AiProblem LIMIT = new AiProblem("CONTEXT", "本轮和必要历史超出模型上下文，请缩短内容或新建会话", "Shorten your question or start a new conversation to fit the context window");
    public static final AiProblem FAILED = new AiProblem("FAILED", "模型调用失败，请检查模型配置和网络", "Model request failed. Check configuration and connectivity");
    public static final AiProblem UNKNOWN = new AiProblem("UNKNOWN", "未确认完整结果，请查看运行记录", "Result unconfirmed. Check run history");
    public static final AiProblem TIMEOUT = new AiProblem("TIMEOUT", "生成超时，已停止", "Generation timed out");
    public static final AiProblem CANCELLED = new AiProblem("CANCELLED", "已停止生成", "Generation stopped");
    public static final AiProblem STORAGE = new AiProblem("STORAGE", "服务暂不可用，请稍后再试", "Service unavailable. Try again later");
}
