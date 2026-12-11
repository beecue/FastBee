package com.fastbee.generator;

import com.alibaba.fastjson2.JSON;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import com.baomidou.dynamic.datasource.annotation.DSTransactional;
import com.fastbee.common.utils.spring.SpringUtils;
import com.fastbee.generator.domain.GenTable;
import com.fastbee.generator.domain.GenTableColumn;
import com.fastbee.generator.mapper.GenTableMapper;
import com.fastbee.generator.service.GenTableServiceImpl;
import com.fastbee.generator.util.VelocityInitializer;
import com.fastbee.generator.util.VelocityUtils;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.BeforeClass;
import org.junit.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import javax.sql.DataSource;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.*;

/**
 * 描述：生成器真实预览、下载、自定义生成及完整Java/XML/Vue3产物的隔离回归。
 * 作者：bill
 * 时间：2026-12-11
 */
public class GeneratorFullPipelineTest {
    private static final String[] DIALECTS = {"MySQL", "Oracle", "PostgreSQL", "Microsoft SQL Server", "DM DBMS"};
    private static final Path OUTPUT = Path.of(System.getProperty("generator.pipeline.directory", "target/r07-pipeline"), System.getProperty("generator.pipeline.run", "candidate"));

    @BeforeClass
    public static void prepareControlledMetadataOnly() {
        DynamicRoutingDataSource routing = new DynamicRoutingDataSource(List.of());
        for (int i = 0; i < DIALECTS.length; i++) {
            String product = DIALECTS[i];
            DatabaseMetaData metadata = proxy(DatabaseMetaData.class, (method, args) -> method.equals("getDatabaseProductName") ? product : null);
            Connection connection = proxy(Connection.class, (method, args) -> {
                if (method.equals("getMetaData")) return metadata;
                if (method.equals("close")) return null;
                throw new AssertionError("禁止执行JDBC操作：" + method);
            });
            DataSource dataSource = proxy(DataSource.class, (method, args) -> {
                if (method.equals("getConnection")) return connection;
                return null;
            });
            routing.addDataSource("Fastbee_metadata_" + i, dataSource);
        }
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        factory.registerSingleton("controlledRouting", routing);
        new SpringUtils().postProcessBeanFactory(factory);
        VelocityInitializer.initVelocity();
    }

    @Test public void subServiceImplCompilesAndKeepsDsTransaction() throws Exception { verify("sub"); }
    @Test public void crudAllJavaXmlAndFrontendAreGenerated() throws Exception { verify("crud"); }
    @Test public void treeAllJavaXmlAndFrontendAreGenerated() throws Exception { verify("tree"); }

    @Test
    public void allFiveSqlDialectsUseProductionSelection() throws Exception {
        for (int i = 0; i < DIALECTS.length; i++) {
            GenTable table = fixture("crud"); table.setDataName("Fastbee_metadata_" + i);
            Map<String, String> generated = service(table).previewCode(7L);
            String template = switch (i) { case 1 -> "vm/sql/oracle/sql.vm"; case 2 -> "vm/sql/postgres/sql.vm"; case 3 -> "vm/sql/sqlserver/sql.vm"; case 4 -> "vm/sql/dameng/sql.vm"; default -> "vm/sql/sql.vm"; };
            assertTrue(template, generated.containsKey(template));
            String sql = generated.get(template); assertTrue(sql.contains("r07:record:list")); assertTrue(sql.contains("r07:record:remove"));
            Path directory = OUTPUT.resolve("dialect-" + i); Files.createDirectories(directory); Files.writeString(directory.resolve("menu.sql"), sql, StandardCharsets.UTF_8);
        }
    }

    private static void verify(String category) throws Exception {
        verify(category, fixture(category), category);
    }

    private static void verify(String category, GenTable table, String outputName) throws Exception {
        GenTableServiceImpl service = service(table);
        Map<String, String> preview = service.previewCode(7L);
        Map<String, String> files = new LinkedHashMap<>();
        for (var entry : preview.entrySet()) files.put(VelocityUtils.getFileName(entry.getKey(), table), entry.getValue());
        Path root = OUTPUT.resolve(outputName).toAbsolutePath(); Files.createDirectories(root);
        for (var entry : files.entrySet()) { Path target = root.resolve(entry.getKey()); assertTrue(target.normalize().startsWith(root)); Files.createDirectories(target.getParent()); Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8); }
        Path classes = root.resolve("classes"); Files.createDirectories(classes);
        var compiler = ToolProvider.getSystemJavaCompiler(); assertNotNull(compiler);
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        List<Path> javaFiles; try (var stream = Files.walk(root)) { javaFiles = stream.filter(file -> file.toString().endsWith(".java")).toList(); }
        boolean compiled;
        try (var manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
            compiled = Boolean.TRUE.equals(compiler.getTask(null, manager, diagnostics, List.of("--release", "21", "-parameters", "-proc:none", "-classpath", classpath, "-d", classes.toString()), null, manager.getJavaFileObjectsFromPaths(javaFiles)).call());
        }
        String errors = diagnostics.getDiagnostics().toString(); Files.writeString(root.resolve("diagnostics.txt"), errors, StandardCharsets.UTF_8);
        Files.writeString(root.resolve("fixture.json"), JSON.toJSONString(table), StandardCharsets.UTF_8);
        assertTrue("完整真实Java产物应使用实际项目classpath编译：" + errors, compiled);
        assertEquals(category.equals("sub") ? 6 : 5, javaFiles.size());
        try (URLClassLoader loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL()}, GeneratorFullPipelineTest.class.getClassLoader())) {
            Class<?> implementation = loader.loadClass(table.getPackageName() + ".service.impl.RecordItemServiceImpl");
            if (category.equals("sub")) {
                long count = java.util.Arrays.stream(implementation.getDeclaredMethods()).filter(method -> method.isAnnotationPresent(DSTransactional.class)).count();
                assertEquals("主子四个写方法必须保留真实多数据源事务注解", 4L, count);
            }
            ClassLoader previous = Thread.currentThread().getContextClassLoader();
            Thread.currentThread().setContextClassLoader(loader);
            try {
                Configuration configuration = new Configuration();
                configuration.getTypeAliasRegistry().registerAlias("RecordItem", loader.loadClass(table.getPackageName() + ".domain.RecordItem"));
                if (category.equals("sub")) configuration.getTypeAliasRegistry().registerAlias("RecordLine", loader.loadClass(table.getPackageName() + ".domain.RecordLine"));
                String xml = preview.get("vm/xml/mapper.xml.vm");
                new XMLMapperBuilder(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), configuration, category + ".xml", configuration.getSqlFragments()).parse();
                assertTrue(configuration.hasStatement(table.getPackageName() + ".mapper.RecordItemMapper.selectRecordItemList"));
                assertTrue(configuration.hasStatement(table.getPackageName() + ".mapper.RecordItemMapper.deleteRecordItemByRecordIds"));
            } finally { Thread.currentThread().setContextClassLoader(previous); }
        }
        byte[] archive = service.downloadCode(table.getTableName()); Map<String, String> archived = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) { for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) archived.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8)); }
        assertEquals("预览与下载由同一生产模板/文件名决定", files, archived);
        assertTrue("默认API应为当前Vue3/TS目标", files.containsKey("vue3/src/api/r07/record.ts"));
        assertTrue(files.containsKey("vue3/src/views/r07/record/index.vue"));
        Path custom = root.resolve("custom"); table.setGenPath(custom.toString()); service.generatorCode(table.getTableName());
        assertTrue("自定义生成也必须输出新前端", Files.exists(custom.resolve("vue3/src/api/r07/record.ts")));
        Files.writeString(root.resolve("result.json"), JSON.toJSONString(Map.of("category", category, "javaCount", javaFiles.size(), "javaCompiled", true, "xmlParsed", true, "previewEqualsDownload", true, "customFrontend", true, "files", files.keySet())), StandardCharsets.UTF_8);
    }

    @Test
    public void frontendControlFixturesUseProductionChain() throws Exception {
        for (String category : List.of("crud", "tree", "sub")) {
            GenTable table = fixture(category);
            for (String[] definition : List.of(new String[]{"integer_state", "integerState", "Integer", "select", "r08_numeric"}, new String[]{"long_state", "longState", "Long", "radio", "r08_numeric"}, new String[]{"string_state", "stringState", "String", "select", "r08_text"}, new String[]{"tags", "tags", "String", "checkbox", "r08_numeric"}, new String[]{"image_url", "imageUrl", "String", "imageUpload", ""})) {
                GenTableColumn field = column(definition[0], definition[1], definition[2], false); field.setHtmlType(definition[3]); field.setDictType(definition[4]);
                if (definition[3].equals("checkbox") || definition[3].equals("imageUpload")) field.setIsQuery("0");
                table.getColumns().add(field);
            }
            verify(category, table, "ui-" + category);
        }
    }

    private static GenTableServiceImpl service(GenTable table) throws Exception {
        GenTableMapper mapper = proxy(GenTableMapper.class, (name, args) -> {
            if (name.equals("selectGenTableById")) return table;
            if (name.equals("selectGenTableByName")) return table.getSubTableName() != null && table.getSubTableName().equals(args[0]) ? table.getSubTable() : table;
            throw new AssertionError("禁止未声明Mapper操作：" + name);
        });
        GenTableServiceImpl service = new GenTableServiceImpl(); var field = GenTableServiceImpl.class.getDeclaredField("genTableMapper"); field.setAccessible(true); field.set(service, mapper);
        var idField = GenTableServiceImpl.class.getDeclaredField("identifierGenerator"); idField.setAccessible(true);
        var nextId = new java.util.concurrent.atomic.AtomicLong(7000);
        idField.set(service, (com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator) ignored -> nextId.incrementAndGet());
        return service;
    }

    private static GenTable fixture(String category) {
        GenTable table = new GenTable(); table.setTableId(7L); table.setTableName("Fastbee_r07_record"); table.setTableComment("生成回归记录"); table.setTplCategory(category); table.setPackageName("com.fastbee.generated.r07." + category); table.setClassName("RecordItem"); table.setModuleName("r07"); table.setBusinessName("record"); table.setFunctionName("生成回归记录"); table.setFunctionAuthor("bill"); table.setDataName("Fastbee_metadata_0"); table.setOptions("{}");
        GenTableColumn pk = column("record_id", "recordId", "Long", true);
        List<GenTableColumn> columns = new ArrayList<>(List.of(pk, column("record_name", "recordName", "String", false), column("amount", "amount", "BigDecimal", false)));
        table.setPkColumn(pk); table.setColumns(columns);
        if (category.equals("tree")) { columns.add(column("parent_id", "parentId", "Long", false)); table.setOptions("{\"treeCode\":\"record_id\",\"treeParentCode\":\"parent_id\",\"treeName\":\"record_name\"}"); }
        if (category.equals("sub")) { GenTable child = new GenTable(); child.setClassName("RecordLine"); child.setTableName("Fastbee_r07_line"); child.setFunctionName("回归明细"); child.setTplCategory("crud"); child.setColumns(List.of(column("line_id", "lineId", "Long", true), column("record_id", "recordId", "Long", false), column("line_name", "lineName", "String", false))); child.setPkColumn(child.getColumns().get(0)); table.setSubTable(child); table.setSubTableName(child.getTableName()); table.setSubTableFkName("record_id"); }
        return table;
    }
    private static GenTableColumn column(String name, String field, String type, boolean pk) { GenTableColumn column = new GenTableColumn(); column.setColumnName(name); column.setJavaField(field); column.setJavaType(type); column.setColumnComment(field); column.setColumnType(type.equals("Long") ? "bigint" : type.equals("BigDecimal") ? "decimal(12,2)" : "varchar(64)"); column.setIsPk(pk ? "1" : "0"); column.setIsIncrement(pk ? "1" : "0"); column.setIsList("1"); column.setIsInsert("1"); column.setIsEdit("1"); column.setIsQuery("1"); column.setQueryType("EQ"); column.setHtmlType("input"); column.setDictType(""); return column; }
    @FunctionalInterface private interface Call { Object invoke(String method, Object[] args) throws Exception; }
    private static <T> T proxy(Class<T> type, Call call) { return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> { if (method.getName().equals("toString")) return "Fastbee_controlled_" + type.getSimpleName(); if (method.getName().equals("hashCode")) return System.identityHashCode(object); if (method.getName().equals("equals")) return object == args[0]; return call.invoke(method.getName(), args); })); }
}
