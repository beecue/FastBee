package com.fastbee.ai.mapper;

import com.fastbee.ai.domain.AiChatSession;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 会话行锁与本人可见的会话列表。 */
@Mapper
public interface AiChatSessionMapper {
    String SESSION = "SELECT session_id,title,status,turn_no,last_message_at FROM ai_chat_session ";
    String VISIBLE = "WHERE user_id=#{user} AND status<>'DELETED' ";
    String FILTER = VISIBLE + "AND (#{title}='' OR LOCATE(#{title},title)>0) AND (#{state}='' OR status=#{state}) ";

    /** 按用户和筛选条件分页，offset 为零基偏移。 */
    @Select(SESSION + FILTER + "ORDER BY last_message_at DESC, session_id DESC LIMIT #{offset},#{size}")
    List<AiChatSession> list(@Param("user") long user, @Param("title") String title, @Param("state") String state,
                       @Param("offset") int offset, @Param("size") int size);

    /** 按与列表相同的范围统计总数。 */
    @Select("SELECT COUNT(*) FROM ai_chat_session " + FILTER)
    long count(@Param("user") long user, @Param("title") String title, @Param("state") String state);

    /** 按当前用户锁定未删除会话，不可见时返回空。 */
    @Select(SESSION + VISIBLE + "AND session_id=#{id} FOR UPDATE")
    AiChatSession lock(@Param("user") long user, @Param("id") String id);

    /** 为首问创建第一轮。 */
    @Insert("""
        INSERT INTO ai_chat_session(session_id,user_id,title,status,turn_no,created_at,last_message_at)
        VALUES(#{id},#{user},#{title},'RUNNING',1,NOW(3),NOW(3))
        """)
    void create(@Param("user") long user, @Param("id") String id, @Param("title") String title);

    /** 仅非运行中本人会话可以分配新轮次。 */
    @Update("""
        UPDATE ai_chat_session SET status='RUNNING',turn_no=turn_no+1,last_message_at=NOW(3)
        WHERE session_id=#{id} AND user_id=#{user} AND status NOT IN ('RUNNING','DELETED')
        """)
    int advance(@Param("user") long user, @Param("id") String id);

    /** 按用户和轮次从运行中转为唯一终态。 */
    @Update("""
        UPDATE ai_chat_session SET status=#{state},last_message_at=NOW(3)
        WHERE session_id=#{id} AND user_id=#{user} AND turn_no=#{turn} AND status='RUNNING'
        """)
    int finish(@Param("user") long user, @Param("id") String id, @Param("turn") int turn, @Param("state") String state);

    /** 判定运行记录是否已超过五分钟恢复阈值。 */
    @Select("""
        SELECT COUNT(*) FROM ai_chat_session WHERE user_id=#{user} AND session_id=#{id}
          AND status='RUNNING' AND last_message_at < DATE_SUB(NOW(3),INTERVAL 5 MINUTE)
        """)
    int expired(@Param("user") long user, @Param("id") String id);

    /** 隐藏非运行中的本人会话并擦除标题。 */
    @Update("""
        UPDATE ai_chat_session SET status='DELETED',title='' WHERE user_id=#{user} AND session_id=#{id}
           AND status NOT IN ('RUNNING','DELETED')
        """)
    int hide(@Param("user") long user, @Param("id") String id);
}
