package com.fastbee.ai.service;

import java.util.List;
import com.fastbee.ai.domain.vo.AiChatMessageVO;

/** 仅查询登录用户可见的问答内容。跨表状态变更由会话服务统一负责。 */
public interface IAiChatMessageService {
    /** 按消息主键顺序返回会话详情，空结果统一视作不存在或不可见。 */
    List<AiChatMessageVO> detail(long user, String session);
}
