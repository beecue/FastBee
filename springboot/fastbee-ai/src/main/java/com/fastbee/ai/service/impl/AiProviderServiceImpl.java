package com.fastbee.ai.service.impl;

import com.fastbee.ai.domain.AiProvider;
import com.fastbee.ai.domain.dto.AiProviderRequest;
import com.fastbee.ai.domain.vo.AiProviderVO;
import com.fastbee.ai.mapper.AiProviderMapper;
import com.fastbee.ai.mapper.AiModelMapper;
import com.fastbee.ai.service.IAiProviderService;
import com.fastbee.ai.support.AiKeys;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.fastbee.ai.support.AiProblem.*;

/** 厂商配置的读写边界。写入与默认模型切换共用厂商行锁。 */
@Service
public class AiProviderServiceImpl implements IAiProviderService {
    private final AiProviderMapper providers;
    private final AiModelMapper models;
    private final AiKeys keys;

    public AiProviderServiceImpl(AiProviderMapper providers, AiModelMapper models, AiKeys keys) {
        this.providers = providers;
        this.models = models;
        this.keys = keys;
    }

    @Override
    public List<AiProviderVO> list() {
        return providers.providers().stream().map(AiProviderVO::of).toList();
    }

    @Override
    public AiProviderVO get(long id) {
        return AiProviderVO.of(providers.provider(id));
    }

    @Override
    @Transactional
    public void save(Long id, AiProviderRequest input, long user) {
        AiCatalogChecks.checkName(input.name());
        if (input.enabled() == null || input.code() == null || !input.code().matches("[A-Za-z0-9_.-]{1,64}")) throw INVALID;
        AiCatalogChecks.checkEndpoint(input.adapter(), input.endpoint());
        providers.lockCatalog();
        AiProvider old = id == null ? null : providers.provider(id);
        if (id != null && old == null) throw MISSING;
        String key = input.apiKey();
        String credential;
        // 留空只能沿用同一适配器、同一地址的密文，防止把原凭据转送到新地址。
        if (key == null || key.isBlank()) {
            if (old == null || !old.configured() || !old.endpoint().equals(input.endpoint())
                || !old.adapter().equals(input.adapter())) throw KEY;
            credential = old.credential();
        } else {
            if (!key.matches("[!-~]{1,1024}")) throw INVALID;
            credential = keys.protect(key, input.adapter(), input.endpoint());
        }
        AiProvider p = new AiProvider(id == null ? 0 : id, input.code(), input.name(), input.adapter(),
                                  input.endpoint(), input.enabled(), credential);
        if (id == null) providers.addProvider(p, user);
        else {
            if (!p.enabled()) models.clearDefault(id, user);
            providers.updateProvider(p, user);
        }
    }

    @Override
    @Transactional
    public void delete(long id) {
        providers.lockCatalog();
        if (models.references(id) > 0) throw REFERENCED;
        if (providers.deleteProvider(id) != 1) throw MISSING;
    }
}
