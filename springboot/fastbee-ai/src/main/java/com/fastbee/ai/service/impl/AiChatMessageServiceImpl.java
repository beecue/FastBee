package com.fastbee.ai.service.impl;

import com.fastbee.ai.mapper.AiChatMessageMapper;
import com.fastbee.ai.service.IAiChatMessageService;
import com.fastbee.ai.domain.vo.AiChatMessageVO;
import com.fastbee.ai.support.AiProblem;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 在消息与本人未删除会话的关联查询中限定读取范围。 */
@Service
public class AiChatMessageServiceImpl implements IAiChatMessageService {
    private final AiChatMessageMapper messages;

    public AiChatMessageServiceImpl(AiChatMessageMapper messages) {
        this.messages = messages;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AiChatMessageVO> detail(long user, String session) {
        var rows = messages.detail(user, session);
        if (rows.isEmpty()) throw AiProblem.MISSING;
        return rows.stream().map(AiChatMessageVO::of).toList();
    }
}
