package com.fastbee.ai.mapper;

import com.fastbee.ai.domain.AiModel;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 仅管理文本模型及唯一默认槽位。 */
@Mapper
public interface AiModelMapper {
    String MODEL = "SELECT model_id,provider_id,code,name,context_length,max_tokens,temperature,top_p,enabled,"
                 + "IFNULL(default_slot=1,0) AS default_model FROM ai_model WHERE model_type='CHAT' ";

    /** 统计指定厂商的模型引用。 */
    @Select("SELECT COUNT(*) FROM ai_model WHERE provider_id=#{id}")
    int references(long id);

    /** 按主键倒序列出聊天模型。 */
    @Select(MODEL + "ORDER BY model_id DESC")
    List<AiModel> models();

    /** 按标识读取文本模型。 */
    @Select(MODEL + "AND model_id=#{id}")
    AiModel model(long id);

    /** 获取已启用的默认模型，缺失时不选其他模型。 */
    @Select(MODEL + "AND enabled=1 AND default_slot=1")
    AiModel active();

    /** 清理指定厂商的默认标志，厂商为空时清理全局默认。 */
    @Update("""
        UPDATE ai_model SET default_slot=NULL,updated_by=#{user},updated_at=NOW(3)
        WHERE default_slot=1 AND (#{provider} IS NULL OR provider_id=#{provider})
        """)
    void clearDefault(@Param("provider") Long provider, @Param("user") long user);

    /** 新增文本模型，非默认槽位写入 NULL。 */
    @Insert("""
        INSERT INTO ai_model (provider_id,code,name,context_length,max_tokens,temperature,top_p,enabled,default_slot,
                              created_by,created_at,updated_by,updated_at)
        VALUES(#{m.providerId},#{m.code},#{m.name},#{m.contextLength},#{m.maxTokens},#{m.temperature},#{m.topP},
               #{m.enabled},IF(#{m.defaultModel},1,NULL),#{user},NOW(3),#{user},NOW(3))
        """)
    void addModel(@Param("m") AiModel m, @Param("user") long user);

    /** 更新配置并同步默认标志。 */
    @Update("""
        UPDATE ai_model SET provider_id=#{m.providerId},code=#{m.code},name=#{m.name},context_length=#{m.contextLength},
          max_tokens=#{m.maxTokens},temperature=#{m.temperature},top_p=#{m.topP},enabled=#{m.enabled},
          default_slot=IF(#{m.defaultModel},1,NULL),updated_by=#{user},updated_at=NOW(3) WHERE model_id=#{m.modelId}
        """)
    void updateModel(@Param("m") AiModel m, @Param("user") long user);

    /** 仅删除指定文本模型，返回影响行数。 */
    @Delete("DELETE FROM ai_model WHERE model_id=#{id} AND model_type='CHAT'")
    int deleteModel(long id);
}
