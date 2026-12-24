package com.fastbee.ai.mapper;

import com.fastbee.ai.domain.AiProvider;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 厂商存取。含密文的实体仅限服务端。 */
@Mapper
public interface AiProviderMapper {
    String PROVIDER = "SELECT provider_id,code,name,adapter,endpoint,enabled,credential FROM ai_provider ";

    /** 统一按主键顺序锁定厂商，串行化配置写入与默认模型切换。 */
    @Select("SELECT provider_id FROM ai_provider ORDER BY provider_id FOR UPDATE")
    List<Long> lockCatalog();

    /** 按标识倒序读取厂商。 */
    @Select(PROVIDER + "ORDER BY provider_id DESC")
    List<AiProvider> providers();

    /** 读取指定厂商，不存在时返回空。 */
    @Select(PROVIDER + "WHERE provider_id=#{id}")
    AiProvider provider(long id);

    /** 保存已加密的厂商配置和审计用户。 */
    @Insert("""
        INSERT INTO ai_provider (code,name,adapter,endpoint,credential,enabled,created_by,created_at,updated_by,updated_at)
        VALUES(#{p.code},#{p.name},#{p.adapter},#{p.endpoint},#{p.credential},#{p.enabled},#{user},NOW(3),#{user},NOW(3))
        """)
    void addProvider(@Param("p") AiProvider p, @Param("user") long user);

    /** 更新已核对归属及密钥的配置。 */
    @Update("""
        UPDATE ai_provider SET code=#{p.code},name=#{p.name},adapter=#{p.adapter},endpoint=#{p.endpoint},
          credential=#{p.credential}, enabled=#{p.enabled},updated_by=#{user},updated_at=NOW(3)
        WHERE provider_id=#{p.providerId}
        """)
    void updateProvider(@Param("p") AiProvider p, @Param("user") long user);

    /** 按主键删除无模型引用的厂商，返回影响行数。 */
    @Delete("DELETE FROM ai_provider WHERE provider_id=#{id}")
    int deleteProvider(long id);
}
