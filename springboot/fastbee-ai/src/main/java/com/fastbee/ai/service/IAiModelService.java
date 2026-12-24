package com.fastbee.ai.service;

import com.fastbee.ai.domain.dto.AiModelRequest;
import com.fastbee.ai.domain.vo.AiModelVO;
import java.util.List;

/** 文本模型管理。标识取自路径，审计用户由当前登录态提供。 */
public interface IAiModelService {
    /** 按标识倒序返回对外可见的模型字段。 */
    List<AiModelVO> list();

    /** 按主键查询详情，不存在时抛出 MISSING。 */
    AiModelVO get(long id);

    /** id 为空则新增，否则更新。配置无效或关联不可用时回滚。 */
    void save(Long id, AiModelRequest input, long user);

    /** 删除指定模型，不存在或引用约束不允许时拒绝。 */
    void delete(long id);
}
