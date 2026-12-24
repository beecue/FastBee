package com.fastbee.ai.service;

import com.fastbee.ai.domain.vo.AiChatPageVO;
import com.fastbee.ai.domain.dto.AiChatSendRequest;
import com.fastbee.ai.agent.AiChatRun;
import com.fastbee.ai.support.AiChatResult;

/** 本人会话生命周期。跨会话行和消息行的状态变化使用同一个短事务。 */
public interface IAiChatSessionService {
    /** 返回按本人、标题及状态筛选的会话和总数。页码从 1 起。 */
    AiChatPageVO list(long user, String title, String state, int page, int size);

    /** 删除本人已结束的会话，仍在生成或已不可见时拒绝。 */
    void delete(long user, String id);

    /** 在模型调用前预占本轮并返回上下文。重复请求、并发续聊或越权均拒绝。 */
    AiChatRun begin(long user, AiChatSendRequest ask);

    /** 将一次生成结果同时写入会话及两条消息。更新数不符时回滚。 */
    void finish(AiChatRun run, AiChatResult result);
}
