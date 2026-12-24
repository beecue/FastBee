package com.fastbee.ai.service.impl;

import com.fastbee.ai.domain.AiModel;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Set;
import static com.fastbee.ai.support.AiProblem.INVALID;

/** 管理写入和运行读取共用同一配置校验，避免直接调用无效存量配置。 */
final class AiCatalogChecks {
    private AiCatalogChecks() {}

    /** 校验 HTTPS 地址和厂商类型。原生接口限指定服务域名，不接受任意路径。 */
    static void checkEndpoint(String adapter, String endpoint) {
        if (adapter == null || !Set.of("OPENAI","DASHSCOPE").contains(adapter) || endpoint == null
                || endpoint.length() > 512 || endpoint.endsWith("/")) throw INVALID;
        URI uri;
        try { uri = URI.create(endpoint); } catch (IllegalArgumentException ex) { throw INVALID; }
        String host = uri.getHost();
        if (!"https".equals(uri.getScheme()) || host == null || !host.contains(".") || host.endsWith(".")
                || !host.matches("[a-zA-Z0-9.-]+[a-zA-Z]") || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null || !uri.getRawPath().matches("[a-zA-Z0-9/._-]*")
                || !uri.normalize().equals(uri) || uri.getPort() > 65535 || uri.getPort() == 0) throw INVALID;
        if ("DASHSCOPE".equals(adapter) && (!uri.getPath().isEmpty() || uri.getPort() != -1
                || !Set.of("dashscope.aliyuncs.com", "dashscope-intl.aliyuncs.com",
                           "dashscope-us.aliyuncs.com").contains(host))) throw INVALID;
    }

    static void checkName(String name) {
        if (name == null || name.isBlank() || name.length() > 100 || !name.equals(name.strip())) throw INVALID;
    }

    /** 校验文本参数、输出预算和启用状态，越界时抛出 INVALID。 */
    static void validate(AiModel m) {
        checkName(m.name());
        if (m.providerId() <= 0 || m.code() == null || !m.code().matches("[A-Za-z0-9_:.][A-Za-z0-9_:./-]{0,127}")
            || m.contextLength() < 1024 || m.contextLength() > 1048576 || m.maxTokens() < 1 || m.maxTokens() > 32768
            || m.maxTokens() + 512 >= m.contextLength() || m.temperature() == null || m.temperature().scale() > 3
            || m.temperature().signum() < 0 || m.temperature().compareTo(BigDecimal.valueOf(2)) > 0
            || m.topP() == null || m.topP().scale() > 3 || m.topP().signum() <= 0 || m.topP().compareTo(BigDecimal.ONE) > 0
            || (m.defaultModel() && !m.enabled())) throw INVALID;
    }
}
