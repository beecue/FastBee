package com.fastbee.system.mapper;


import com.fastbee.common.mybatis.mapper.BaseMapperX;
import com.fastbee.system.domain.AppPreferences;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * APP用户偏好设置Mapper接口
 */
public interface AppPreferencesMapper extends BaseMapperX<AppPreferences>
{
    /** 偏好首存前没有可锁定的记录。用当前用户的主键行串行化同一用户的保存。 */
    @Select("SELECT user_id FROM sys_user WHERE user_id = #{userId} AND del_flag = '0' FOR UPDATE")
    Long lockPreferenceOwner(@Param("userId") Long userId);
}
