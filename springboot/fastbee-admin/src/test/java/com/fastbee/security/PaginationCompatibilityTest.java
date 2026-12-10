package com.fastbee.security;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.pagination.DialectFactory;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.pagehelper.parser.defaults.DefaultCountSqlParser;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import org.junit.Test;
import static org.junit.Assert.*;

/** 只解析与生成SQL，不建立JDBC连接。 */
public class PaginationCompatibilityTest {
    @Test public void pageHelperAndMybatisPlusShareOneCompatibleCountParser() throws Exception {
        String sql="select u.user_id, u.user_name from sys_user u where u.status = '0' order by u.user_id";
        String ph=new DefaultCountSqlParser().getSmartCountSql(sql,"0");
        String mp=new PaginationInnerInterceptor(DbType.MYSQL).autoCountSql(new Page<>(2,20),sql);
        assertTrue(ph.toLowerCase().contains("count(")); assertTrue(mp.toLowerCase().contains("count("));
        assertFalse(ph.toLowerCase().contains("order by")); assertFalse(mp.toLowerCase().contains("order by"));
        assertNotNull(CCJSqlParserUtil.parse(ph)); assertNotNull(CCJSqlParserUtil.parse(mp));
    }
    @Test public void groupedAndJoinedQueriesKeepTheirCountAndDatabaseDialects() throws Exception {
        for(String sql:new String[]{"select status,count(*) from sys_user group by status", "select u.user_id from sys_user u left join sys_dept d on d.dept_id=u.dept_id where d.status='0'"}) {
            assertNotNull(CCJSqlParserUtil.parse(new DefaultCountSqlParser().getSmartCountSql(sql,"0")));
            assertNotNull(CCJSqlParserUtil.parse(new PaginationInnerInterceptor(DbType.MYSQL).autoCountSql(new Page<>(1,10),sql)));
        }
        for(DbType type:new DbType[]{DbType.MYSQL,DbType.POSTGRE_SQL,DbType.SQL_SERVER,DbType.ORACLE,DbType.DM}) {
            String paged=DialectFactory.getDialect(type).buildPaginationSql("select user_id from sys_user",20,10).getDialectSql();
            assertNotNull(type.name(),paged); assertTrue(type.name(),paged.contains("?"));
        }
    }
}
