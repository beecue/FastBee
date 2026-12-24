package com.fastbee.ai.service.impl;

import com.fastbee.ai.domain.AiProvider;
import com.fastbee.ai.domain.dto.AiModelRequest;
import com.fastbee.ai.domain.vo.AiModelVO;
import com.fastbee.ai.mapper.AiProviderMapper;
import com.fastbee.ai.mapper.AiModelMapper;
import com.fastbee.ai.service.IAiModelService;
import com.fastbee.ai.support.AiKeys;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.fastbee.ai.domain.AiModel;
import static com.fastbee.ai.support.AiProblem.*;

/** 模型配置的读写边界。写入与默认模型切换共用厂商行锁。 */
@Service
public class AiModelServiceImpl implements IAiModelService {
    private final AiProviderMapper providers;
    private final AiModelMapper models;
    private final AiKeys keys;

    public AiModelServiceImpl(AiProviderMapper providers, AiModelMapper models, AiKeys keys) {
        this.providers = providers;
        this.models = models;
        this.keys = keys;
    }

    @Override
    public List<AiModelVO> list() {
        return models.models().stream().map(AiModelVO::of).toList();
    }

    @Override
    public AiModelVO get(long id) {
        return AiModelVO.of(models.model(id));
    }

    @Override
    @Transactional
    public void save(Long id, AiModelRequest input, long user) {
        if (input.enabled() == null || input.defaultModel() == null) throw INVALID;
        AiModel m = new AiModel(id == null ? 0 : id, input.providerId(), input.code(), input.name(),
            input.contextLength(), input.maxTokens(), input.temperature(), input.topP(), input.enabled(), input.defaultModel());
        AiCatalogChecks.validate(m);
        providers.lockCatalog();
        if (id != null && models.model(id) == null) throw MISSING;
        AiProvider p = providers.provider(m.providerId());
        if (p == null) throw MISSING;
        // 锁内先验证厂商与凭据，再清空旧槽位。写入失败时整个切换随事务回滚。
        if (m.defaultModel()) {
            if (!p.enabled()) throw DISABLED;
            keys.open(p);
            models.clearDefault(null, user);
        }
        if (id == null) models.addModel(m, user);
        else models.updateModel(m, user);
    }

    @Override
    @Transactional
    public void delete(long id) {
        providers.lockCatalog();
        if (models.deleteModel(id) != 1) throw MISSING;
    }
}
