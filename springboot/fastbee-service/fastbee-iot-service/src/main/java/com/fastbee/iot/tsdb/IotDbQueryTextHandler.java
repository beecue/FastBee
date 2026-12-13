package com.fastbee.iot.tsdb;

import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.StringTypeHandler;

import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * 仅供 IoTDB 1.3.3 日志读取的查询参数使用。该驱动将 SELECT 的 setString 值原样写入查询，
 * 因此在参数边界加文本定界，并将值内的单引号成对编码。LIKE 的通配符由映射负责。
 */
public final class IotDbQueryTextHandler extends StringTypeHandler {
    @Override
    public void setNonNullParameter(PreparedStatement statement, int index, String value, JdbcType jdbcType)
            throws SQLException {
        statement.setString(index, "'" + value.replace("'", "''") + "'");
    }
}
