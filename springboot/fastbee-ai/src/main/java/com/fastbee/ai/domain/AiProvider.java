package com.fastbee.ai.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 厂商持久化数据。credential 是仅供服务端解密的密文，严禁写日志或映射到响应。
 * @param endpoint 已校验的服务地址，与适配类型共同绑定凭据
 */
public record AiProvider(long providerId, String code, String name, String adapter, String endpoint,
                         boolean enabled, @JsonIgnore String credential) {
    /** 仅提供是否已设置密钥的标识。 */
    public boolean configured() { return credential != null && !credential.isBlank(); }

    @Override public String toString() { return "AiProvider#" + providerId; }
}
