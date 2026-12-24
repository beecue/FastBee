package com.fastbee.ai.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 按当前用户及筛选条件统计的会话分页。 */
public record AiChatPageVO(
    @Schema(description = "当页会话，按最近消息倒序") List<AiChatSessionVO> rows,
    @Schema(description = "本人匹配条件的总会话数") long total) {}
