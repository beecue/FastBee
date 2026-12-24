package com.fastbee.ai.service.impl;

import com.fastbee.ai.agent.*;
import com.fastbee.ai.domain.*;
import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.domain.vo.AiChatPageVO;
import com.fastbee.ai.domain.vo.AiChatSessionVO;
import com.fastbee.ai.mapper.*;
import com.fastbee.ai.service.IAiChatSessionService;
import com.fastbee.ai.support.AiChatResult;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static com.fastbee.ai.support.AiProblem.*;

/** 负责本人会话分页、删除、申请轮次和终态提交，任何事务均不等待模型生成。 */
@Service
public class AiChatSessionServiceImpl implements IAiChatSessionService {
    private final AiProviderMapper providers;
    private final AiModelMapper models;
    private final AiChatSessionMapper sessions;
    private final AiChatMessageMapper messages;

    public AiChatSessionServiceImpl(AiProviderMapper providers, AiModelMapper models,
                                    AiChatSessionMapper sessions, AiChatMessageMapper messages) {
        this.providers = providers;
        this.models = models;
        this.sessions = sessions;
        this.messages = messages;
    }

    @Override
    @Transactional(readOnly = true)
    public AiChatPageVO list(long user, String title, String state, int page, int size) {
        if (page < 1 || page > 1000000 || size < 1 || size > 100 || title.length() > 100
            || !Set.of("", "RUNNING", "SUCCESS", "FAILED", "TIMEOUT", "CANCELLED", "UNKNOWN").contains(state)) throw INVALID;
        var rows = sessions.list(user, title, state, (page - 1) * size, size);
        return new AiChatPageVO(rows.stream().map(AiChatSessionVO::of).toList(), sessions.count(user, title, state));
    }

    /** 只锁定本人的可见会话。运行中拒绝并发，过期的未确认轮次记为 UNKNOWN。 */
    private AiChatSession lockAvailable(long user, String id) {
        AiChatSession session = sessions.lock(user, id);
        if (session == null) throw MISSING;
        if ("RUNNING".equals(session.status())) {
            if (sessions.expired(user, id) != 1) throw BUSY;
            persist(user, id, session.turnNo(), new AiChatResult("UNKNOWN", "", "UNKNOWN", 0, null, null));
        }
        return session;
    }

    @Override
    @Transactional
    public void delete(long user, String id) {
        lockAvailable(user, id);
        if (sessions.hide(user, id) != 1) throw MISSING;
        messages.erase(user, id);
    }

    /**
     * 独立短事务保证不会继承调用方已有的读取快照。提交成功后，流服务才能调用模型。
     * @param user 登录用户标识，仅允许续聊本人的会话
     * @param ask 已按白名单检查的文字请求
     * @return 绑定真实消息主键的单轮运行数据
     * @throws com.fastbee.ai.support.AiProblem 会话不可用、重放、参数或模型配置无效
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AiChatRun begin(long user, AiChatSendRequest ask) {
        boolean fresh = ask.sessionId() == null;
        String session = fresh ? UUID.randomUUID().toString() : ask.sessionId();
        // 续聊先锁会话再做任何普通查询。若上一轮刚提交，首次一致性读必须看到该轮完整问答。
        int turn = fresh ? 1 : lockAvailable(user, session).turnNo() + 1;
        if (messages.seen(user, ask.requestId()) != 0) throw REPLAY;
        // 显式选模不回退。后续历史裁剪、消息预占和模型调用共用同一份配置。
        AiModel model = ask.modelId() == null ? models.active() : models.model(ask.modelId());
        if (model == null || !model.enabled()) throw ask.modelId() == null ? DEFAULT : MISSING;
        AiCatalogChecks.validate(model);
        AiProvider provider = providers.provider(model.providerId());
        if (provider == null || !provider.enabled()) throw DISABLED;
        AiCatalogChecks.checkEndpoint(provider.adapter(), provider.endpoint());
        List<AiChatTurn> history = TextAgent.context(fresh ? List.of() : messages.history(user, session), model, ask.message());
        if (fresh) {
            String msg = ask.message();
            int end = msg.offsetByCodePoints(0, Math.min(48, msg.codePointCount(0, msg.length())));
            sessions.create(user, session, msg.substring(0, end));
        } else if (sessions.advance(user, session) != 1) throw BUSY;
        try {
            messages.reserve(new AiChatRun(user, session, ask.requestId(), turn, 0, provider, model, history, ask.message()));
        } catch (DuplicateKeyException duplicate) {
            // 事务同时回滚本次会话创建或序号分配。
            throw REPLAY;
        }
        return new AiChatRun(user, session, ask.requestId(), turn, messages.answerId(user, ask.requestId()),
                       provider, model, history, ask.message());
    }

    @Override
    @Transactional
    public void finish(AiChatRun run, AiChatResult result) {
        persist(run.user(), run.session(), run.turn(), result);
    }

    /** 先条件更新会话，再写同轮问答。任何一行状态不符都不能确认成功。 */
    private void persist(long user, String session, int turn, AiChatResult result) {
        if (sessions.finish(user, session, turn, result.status()) != 1
            || messages.complete(user, session, turn, result) != 2) throw UNKNOWN;
    }
}
