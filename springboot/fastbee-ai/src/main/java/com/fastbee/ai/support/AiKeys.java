package com.fastbee.ai.support;

import java.nio.charset.StandardCharsets;
import com.fastbee.ai.domain.AiProvider;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 服务端厂商密钥保护。主密钥仅从外部配置读取，不持久化。 */
@Component
public final class AiKeys {
    private final SecureRandom random = new SecureRandom();
    private final String encoded;

    public AiKeys(@Value("${fastbee.ai.master-key:}") String encoded) { this.encoded = encoded; }

    // 外部注入 32 字节主密钥，绑定适配类型和地址，不能把已配置的凭据移到另一服务。
    private Cipher cipher(int mode, byte[] iv, String adapter, String endpoint) throws Exception {
        byte[] key = Base64.getDecoder().decode(encoded);
        try {
            if (key.length != 32) throw AiProblem.KEY;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            c.updateAAD((adapter + "\n" + endpoint).getBytes(StandardCharsets.UTF_8));
            return c;
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    /** 以随机 IV 加密，绑定厂商类型与地址。主密钥不可用时抛出 KEY。 */
    public String protect(String key, String adapter, String endpoint) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            byte[] data = cipher(Cipher.ENCRYPT_MODE, iv, adapter, endpoint).doFinal(key.getBytes(StandardCharsets.UTF_8));
            return "v1." + Base64.getEncoder().encodeToString(iv) + "." + Base64.getEncoder().encodeToString(data);
        } catch (Exception ex) {
            throw AiProblem.KEY;
        }
    }

    /** 仅为实际调用或校验解密，失败统一抛出 KEY，不包含上游详情。 */
    public String open(AiProvider provider) {
        try {
            String[] parts = provider.credential().split("[.]");
            if (parts.length != 3 || !"v1".equals(parts[0])) throw AiProblem.KEY;
            byte[] iv = Base64.getDecoder().decode(parts[1]);
            if (iv.length != 12) throw AiProblem.KEY;
            return new String(cipher(Cipher.DECRYPT_MODE, iv, provider.adapter(), provider.endpoint())
                .doFinal(Base64.getDecoder().decode(parts[2])), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw AiProblem.KEY;
        }
    }
}
