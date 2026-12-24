package com.fastbee.ai.agent;

import com.fastbee.ai.domain.AiProvider;
import com.fastbee.ai.domain.AiModel;
import java.util.List;

/**
 * 预占成功的单轮内部快照，仅在服务端使用。调用模型前事务已结束。
 * @param user 登录用户标识
 * @param messageId 助手消息主键，预占前为零，传给前端时转换为十进制字符串
 * @param history 按先后排列的成功轮次，不含本轮
 */
public record AiChatRun(long user, String session, String request, int turn, long messageId,
                        AiProvider provider, AiModel model, List<AiChatTurn> history, String question) {
    @Override public String toString() { return "AiChatRun#" + request; }
}
