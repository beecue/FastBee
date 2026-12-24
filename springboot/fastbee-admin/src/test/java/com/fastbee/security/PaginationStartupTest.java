package com.fastbee.security;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.fastbee.framework.mybatis.config.MybatisPlusConfig;
import com.github.pagehelper.PageInterceptor;
import org.apache.ibatis.builder.StaticSqlSource;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.executor.SimpleExecutor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.DeferredImportSelector;
import org.springframework.context.annotation.Import;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.core.io.ClassPathResource;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/** 只加载分页相关的 Spring Boot 自动配置，不连接数据库或启动服务。 */
public class PaginationStartupTest {

    @Import(PaginationImports.class)
    static class PaginationContext {
    }

    static class PaginationImports implements DeferredImportSelector {
        @Override
        public String[] selectImports(AnnotationMetadata metadata) {
            return ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader())
                    .getCandidates().stream()
                    .filter(name -> name.equals("com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration")
                            || name.startsWith("com.github.pagehelper.autoconfigure."))
                    .toArray(String[]::new);
        }
    }

    @Test
    public void registersEachPaginationPluginOnce() throws IOException, SQLException {
        try (var context = new AnnotationConfigApplicationContext()) {
            var sources = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
            sources.forEach(context.getEnvironment().getPropertySources()::addLast);
            context.registerBean(DataSource.class, () -> new DriverManagerDataSource());
            context.register(MybatisPlusConfig.class, PaginationContext.class);
            context.refresh();

            Configuration configuration = context.getBean(SqlSessionFactory.class).getConfiguration();
            var plugins = configuration.getInterceptors();
            assertEquals(1, plugins.stream().filter(MybatisPlusInterceptor.class::isInstance).count());
            assertEquals(1, plugins.stream().filter(PageInterceptor.class::isInstance).count());
            verifyMethodPagination(configuration);
        }
    }

    private static void verifyMethodPagination(Configuration configuration) throws SQLException {
        // 走真实拦截器链，在 JDBC 前捕获 SQL。方法参数触发分页，countSql=false 禁止计数查询。
        List<String> queries = new ArrayList<>();
        Executor executor = new SimpleExecutor(configuration, null) {
            @Override
            public <E> List<E> doQuery(MappedStatement statement, Object parameter, RowBounds bounds,
                                       ResultHandler handler, BoundSql sql) {
                queries.add(sql.getSql().replaceAll("\\s+", " ").trim());
                return List.of();
            }
        };
        for (var plugin : configuration.getInterceptors()) {
            executor = (Executor) plugin.plugin(executor);
        }
        var source = new StaticSqlSource(configuration, "SELECT user_id FROM sys_user");
        var statement = new MappedStatement.Builder(configuration, "test.page", source, SqlCommandType.SELECT).build();
        var args = new HashMap<>(Map.of("pageNum", 2, "pageSize", 10, "countSql", false));
        executor.query(statement, args, RowBounds.DEFAULT, null);
        assertEquals(List.of("SELECT user_id FROM sys_user LIMIT ?, ?"), queries);
    }
}
