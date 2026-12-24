package com.fastbee.ai.mapper;

import com.fastbee.ai.domain.AiChatMessage;
import java.util.List;
import org.apache.ibatis.annotations.*;
import com.fastbee.ai.agent.AiChatRun;
import com.fastbee.ai.agent.AiChatTurn;
import com.fastbee.ai.support.AiChatResult;

/** 问答消息及按用户和请求标识去重的占位。 */
@Mapper
public interface AiChatMessageMapper {
    /** 核对当前用户与会话后读取有序消息。 */
    @Select("""
        SELECT m.message_id,m.turn_no,m.role,m.content,m.provider_code,m.model_code,m.status,m.error_code,
               m.elapsed_ms,m.input_tokens,m.output_tokens,m.created_at
        FROM ai_chat_message m JOIN ai_chat_session s ON s.session_id=m.session_id AND s.user_id=m.user_id
        WHERE s.user_id=#{user} AND s.session_id=#{id} AND s.status<>'DELETED' ORDER BY m.message_id
        """)
    List<AiChatMessage> detail(@Param("user") long user, @Param("id") String id);

    /** 由近到远取最多 64 对成功问答，跳过未完成、中止及失败轮次。 */
    @Select("""
        SELECT q.content AS question,a.content AS answer FROM ai_chat_message q
        JOIN ai_chat_message a ON a.session_id=q.session_id AND a.user_id=q.user_id
          AND a.turn_no=q.turn_no AND a.request_id=q.request_id
        WHERE q.session_id=#{id} AND q.user_id=#{user} AND q.role='user' AND a.role='assistant'
          AND q.status='SUCCESS' AND a.status='SUCCESS' ORDER BY q.turn_no DESC LIMIT 64
        """)
    List<AiChatTurn> history(@Param("user") long user, @Param("id") String id);

    /** 按登录用户查重，已删除正文仍保留请求标识。 */
    @Select("SELECT COUNT(*) FROM ai_chat_message WHERE user_id=#{user} AND request_id=#{request}")
    int seen(@Param("user") long user, @Param("request") String request);

    /** 同一语句预占一问一答，唯一约束拦截并发重放。 */
    @Insert("""
        INSERT INTO ai_chat_message(session_id,user_id,turn_no,request_id,role,content,provider_code,model_code,status,created_at)
        VALUES(#{session},#{user},#{turn},#{request},'user',#{question},#{provider.code},#{model.code},'RUNNING',NOW(3)),
              (#{session},#{user},#{turn},#{request},'assistant','',#{provider.code},#{model.code},'RUNNING',NOW(3))
        """)
    void reserve(AiChatRun run);

    /** 读取本次请求的助手消息主键。 */
    @Select("SELECT message_id FROM ai_chat_message WHERE user_id=#{user} AND request_id=#{request} AND role='assistant'")
    long answerId(@Param("user") long user, @Param("request") String request);

    /** 条件更新同轮两条消息，只有回答保存耗时和用量。 */
    @Update("""
        UPDATE ai_chat_message SET status=#{r.status},error_code=#{r.error},
          content=IF(role='assistant',#{r.answer},content),elapsed_ms=IF(role='assistant',#{r.elapsedMs},NULL),
          input_tokens=IF(role='assistant',#{r.input},NULL),output_tokens=IF(role='assistant',#{r.output},NULL)
        WHERE user_id=#{user} AND session_id=#{id} AND turn_no=#{turn} AND status='RUNNING'
        """)
    int complete(@Param("user") long user, @Param("id") String id, @Param("turn") int turn, @Param("r") AiChatResult result);

    /** 按当前用户和会话擦除正文，保留去重记录。 */
    @Update("UPDATE ai_chat_message SET content='',status='DELETED' WHERE user_id=#{user} AND session_id=#{id}")
    void erase(@Param("user") long user, @Param("id") String id);
}
