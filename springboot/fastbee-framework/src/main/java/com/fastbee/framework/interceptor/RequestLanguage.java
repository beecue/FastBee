package com.fastbee.framework.interceptor;

import com.fastbee.common.constant.Constants;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;

/** 只接受平台支持的语言标签，非法或未知输入回退中文。 */
public final class RequestLanguage {
    private RequestLanguage() { }
    public static Locale normalize(String value) {
        if (value == null || value.length() > 16) return Locale.SIMPLIFIED_CHINESE;
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "en", "en-us" -> Locale.US;
            case "zh", "zh-cn" -> Locale.SIMPLIFIED_CHINESE;
            default -> Locale.SIMPLIFIED_CHINESE;
        };
    }
    public static Locale resolve(HttpServletRequest request, String sessionLanguage) {
        String language = request.getHeader(Constants.LANGUAGE);
        if (language == null || language.isBlank()) language = request.getParameter("lang");
        if (language == null || language.isBlank()) language = sessionLanguage;
        return normalize(language);
    }
}
