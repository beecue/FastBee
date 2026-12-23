package com.fastbee.system.mapper;

import com.fastbee.common.utils.DictUtils;
import org.apache.ibatis.type.StringTypeHandler;
import java.sql.ResultSet;
import java.sql.SQLException;

/** 仅用于显式声明三列上下文的展示结果，不改变原始缓存查询及写入映射。 */
public final class DisplayLabelHandler extends StringTypeHandler {
    @Override
    public String getNullableResult(ResultSet rs, String column) throws SQLException {
        return DictUtils.displayLabel(rs.getString(column), rs.getString("display_source"),
                rs.getString("display_english"), rs.getString("display_language"));
    }
}
