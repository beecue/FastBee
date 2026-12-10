package com.fastbee.generator;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.alibaba.fastjson2.JSON;
import com.fastbee.common.constant.GenConstants;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.BaseEntity;
import com.fastbee.common.core.domain.TreeEntity;
import com.fastbee.common.core.page.TableDataInfo;
import com.fastbee.generator.domain.GenTable;
import com.fastbee.generator.domain.GenTableColumn;
import com.fastbee.generator.util.VelocityInitializer;
import com.fastbee.generator.util.VelocityUtils;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.velocity.app.Velocity;
import org.junit.BeforeClass;
import org.junit.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** 生产模板的纯JVM回归：不加载应用配置、连接数据库或实例化生成控制器。 */
public class GeneratorControllerTemplateTest {
    private static final String CONTROLLER_TEMPLATE = "vm/java/controller.java.vm";
    private static final String CLASS_NAME = "TemplateRecord";
    private static final String BUSINESS_NAME = "templateRecord";
    private static final String PERMISSION_PREFIX = "r04:" + BUSINESS_NAME;
    private static final String BASE_PATH = "/r04/" + BUSINESS_NAME;
    private static final List<String> SUFFIXES = List.of("list", "export", "query", "add", "edit", "remove");

    @BeforeClass
    public static void initializeProductionVelocity() {
        VelocityInitializer.initVelocity();
    }

    @Test
    public void crudControllerCompilesWithPermissionsAndPagination() throws Exception {
        verifyGeneratedController(GenConstants.TPL_CRUD);
    }

    @Test
    public void treeControllerCompilesWithPermissionsAndTreeResponse() throws Exception {
        verifyGeneratedController(GenConstants.TPL_TREE);
    }

    @Test
    public void subControllerCompilesWithPermissionsAndPagination() throws Exception {
        verifyGeneratedController(GenConstants.TPL_SUB);
    }

    private void verifyGeneratedController(String category) throws Exception {
        GenTable table = table(category);
        assertEquals(1, (table.isCrud() ? 1 : 0) + (table.isTree() ? 1 : 0) + (table.isSub() ? 1 : 0));
        Path module = Path.of(System.getProperty("basedir", ".")).toAbsolutePath().normalize();
        String phase = System.getProperty("generator.template.run", "current");
        assertTrue("证据批次名必须限定在target目录", phase.matches("[a-z0-9-]{1,40}"));
        Path root = module.resolve("target/r04-r03-fix/" + phase + "/" + category).normalize();
        assertTrue(root.startsWith(module.resolve("target/r04-r03-fix")));
        Path sources = root.resolve("sources");
        Path classes = root.resolve("classes");
        Files.createDirectories(sources);
        Files.createDirectories(classes);

        Path production = module.resolve("src/main/resources/" + CONTROLLER_TEMPLATE);
        byte[] templateBytes = Files.readAllBytes(production);
        var resource = getClass().getClassLoader().getResource(CONTROLLER_TEMPLATE);
        assertNotNull("必须使用classpath内的生产模板", resource);
        try (var input = resource.openStream()) {
            assertArrayEquals("源码模板与实际加载资源必须一致", templateBytes, input.readAllBytes());
        }

        var context = VelocityUtils.prepareContext(table);
        // 固定注释日期，使修复前后的相同元数据渲染可以逐字节对比。
        context.put("datetime", "2000-01-01");
        List<String> templates = new ArrayList<>(List.of("vm/java/domain.java.vm", "vm/java/service.java.vm", CONTROLLER_TEMPLATE));
        if (table.isSub()) templates.add("vm/java/sub-domain.java.vm");
        List<Path> javaFiles = new ArrayList<>();
        List<Map<String, Object>> sourceRecords = new ArrayList<>();
        String controller = null;
        Path controllerFile = null;
        for (String template : templates) {
            StringWriter writer = new StringWriter();
            Velocity.getTemplate(template, StandardCharsets.UTF_8.name()).merge(context, writer);
            String generated = writer.toString();
            assertFalse(template, generated.contains("@PreAuthorize"));
            assertFalse(template, Pattern.compile("javax\\.(servlet|validation|annotation)\\.").matcher(generated).find());
            assertFalse(template, generated.contains("io.swagger.annotations") || generated.contains("springfox"));
            Path file = sources.resolve(VelocityUtils.getFileName(template, table));
            Files.createDirectories(file.getParent());
            Files.writeString(file, generated, StandardCharsets.UTF_8);
            javaFiles.add(file);
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("template", template);
            record.put("source", root.relativize(file).toString().replace('\\', '/'));
            record.put("sha256", sha256(Files.readAllBytes(file)));
            sourceRecords.add(record);
            if (CONTROLLER_TEMPLATE.equals(template)) {
                controller = generated;
                controllerFile = file;
            }
        }
        assertNotNull(controller);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull("需要完整JDK以实际编译生成Java", compiler);
        verifyListBody(compiler, controllerFile, table.isTree());

        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        List<String> options = List.of("--release", "21", "-parameters", "-encoding", "UTF-8", "-proc:none",
                "-classpath", classpath, "-d", classes.toString());
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        boolean compiled;
        try (var manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            compiled = Boolean.TRUE.equals(compiler.getTask(null, manager, diagnostics, options, null,
                    manager.getJavaFileObjectsFromPaths(javaFiles)).call());
        }
        List<String> messages = diagnostics.getDiagnostics().stream().map(d -> d.getKind() + " " + d.getCode()
                + " " + (d.getSource() == null ? "" : d.getSource().getName()) + ":" + d.getLineNumber()
                + ":" + d.getColumnNumber() + " " + d.getMessage(Locale.ROOT)).toList();
        Files.writeString(root.resolve("diagnostics.txt"), String.join("\n", messages) + "\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("fixture.json"), JSON.toJSONString(table), StandardCharsets.UTF_8);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("category", category);
        result.put("phase", phase);
        result.put("sourceTemplateSha256", sha256(templateBytes));
        result.put("loadedResource", resource.toExternalForm());
        result.put("javaVersion", System.getProperty("java.version"));
        result.put("compilerClasspathSha256", sha256(classpath.getBytes(StandardCharsets.UTF_8)));
        result.put("sources", sourceRecords);
        result.put("compiled", compiled);
        result.put("errors", diagnostics.getDiagnostics().stream().filter(d -> d.getKind() == Diagnostic.Kind.ERROR).count());
        result.put("listBodyContract", table.isTree() ? "success(list), without startPage" : "startPage, getDataTable(list)");
        result.put("permissionTypeOrigin", SaCheckPermission.class.getProtectionDomain().getCodeSource().getLocation().toExternalForm());
        result.put("servletTypeOrigin", HttpServletResponse.class.getProtectionDomain().getCodeSource().getLocation().toExternalForm());
        Files.writeString(root.resolve("result.json"), JSON.toJSONString(result), StandardCharsets.UTF_8);
        System.out.println("R04_TEMPLATE category=" + category + " compiled=" + compiled + " errors=" + result.get("errors"));
        assertTrue("生产模板生成的" + category + "类型Controller必须可编译：\n" + String.join("\n", messages), compiled);

        try (var loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL()}, getClass().getClassLoader())) {
            Class<?> model = Class.forName(table.getPackageName() + ".domain." + CLASS_NAME, false, loader);
            Class<?> type = Class.forName(table.getPackageName() + ".controller." + CLASS_NAME + "Controller", false, loader);
            assertEquals(table.isTree() ? TreeEntity.class : BaseEntity.class, model.getSuperclass());
            assertArrayEquals(new String[]{BASE_PATH}, type.getAnnotation(RequestMapping.class).value());
            List<Method> methods = List.of(type.getDeclaredMethod("list", model),
                    type.getDeclaredMethod("export", HttpServletResponse.class, model),
                    type.getDeclaredMethod("getInfo", Long.class), type.getDeclaredMethod("add", model),
                    type.getDeclaredMethod("edit", model), type.getDeclaredMethod("remove", Long[].class));
            assertEquals(6, Arrays.stream(type.getDeclaredMethods()).filter(m -> m.isAnnotationPresent(SaCheckPermission.class)).count());
            for (int i = 0; i < methods.size(); i++) {
                Method method = methods.get(i);
                assertArrayEquals(new String[]{PERMISSION_PREFIX + ":" + SUFFIXES.get(i)}, method.getAnnotation(SaCheckPermission.class).value());
                assertTrue(method.getName(), Arrays.stream(method.getParameters()).allMatch(java.lang.reflect.Parameter::isNamePresent));
            }
            assertArrayEquals(new String[]{"/list"}, methods.get(0).getAnnotation(GetMapping.class).value());
            assertArrayEquals(new String[]{"/export"}, methods.get(1).getAnnotation(PostMapping.class).value());
            assertArrayEquals(new String[]{"/{recordId}"}, methods.get(2).getAnnotation(GetMapping.class).value());
            assertEquals(0, methods.get(3).getAnnotation(PostMapping.class).value().length);
            assertEquals(0, methods.get(4).getAnnotation(PutMapping.class).value().length);
            assertArrayEquals(new String[]{"/{recordIds}"}, methods.get(5).getAnnotation(DeleteMapping.class).value());
            assertEquals("recordId", methods.get(2).getParameters()[0].getAnnotation(PathVariable.class).value());
            assertNotNull(methods.get(3).getParameters()[0].getAnnotation(RequestBody.class));
            assertNotNull(methods.get(4).getParameters()[0].getAnnotation(RequestBody.class));
            assertEquals("recordIds", methods.get(5).getParameters()[0].getName());
            assertEquals(table.isTree() ? AjaxResult.class : TableDataInfo.class, methods.get(0).getReturnType());
            assertEquals(void.class, methods.get(1).getReturnType());
            for (int i = 2; i < methods.size(); i++) assertEquals(AjaxResult.class, methods.get(i).getReturnType());
            if (table.isSub()) assertEquals(List.class, model.getDeclaredMethod("getTemplateRecordLineList").getReturnType());
        }
        result.put("permissionHttpAndReturnContracts", "PASS");
        List<Map<String, Object>> classRecords = new ArrayList<>();
        try (var stream = Files.walk(classes)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".class")).sorted().toList()) {
                byte[] bytes = Files.readAllBytes(file);
                int major = ((bytes[6] & 255) << 8) | (bytes[7] & 255);
                assertEquals("生成类必须使用Java21", 65, major);
                classRecords.add(Map.of("path", root.relativize(file).toString().replace('\\', '/'), "sha256", sha256(bytes), "major", major));
            }
        }
        assertEquals(javaFiles.size(), classRecords.size());
        result.put("classes", classRecords);
        Files.writeString(root.resolve("result.json"), JSON.toJSONString(result), StandardCharsets.UTF_8);
    }

    /** 在语法树中检查分页与树表响应调用；不执行控制器或访问数据库。 */
    private static void verifyListBody(JavaCompiler compiler, Path controller, boolean tree) throws Exception {
        try (var manager = compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
            JavacTask parser = (JavacTask) compiler.getTask(null, manager, null, List.of("--release", "21", "-proc:none"),
                    null, manager.getJavaFileObjectsFromPaths(List.of(controller)));
            var unit = parser.parse().iterator().next();
            ClassTree type = (ClassTree) unit.getTypeDecls().get(0);
            MethodTree list = type.getMembers().stream().filter(m -> m instanceof MethodTree)
                    .map(m -> (MethodTree) m).filter(m -> m.getName().contentEquals("list")).findFirst().orElseThrow();
            List<String> calls = new ArrayList<>();
            List<String> returns = new ArrayList<>();
            new TreeScanner<Void, Void>() {
                @Override public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
                    calls.add(node.getMethodSelect().toString()); return super.visitMethodInvocation(node, unused);
                }
                @Override public Void visitReturn(ReturnTree node, Void unused) {
                    returns.add(node.getExpression().toString()); return super.visitReturn(node, unused);
                }
            }.scan(list.getBody(), null);
            assertEquals(tree ? 0 : 1, Collections.frequency(calls, "startPage"));
            assertEquals(List.of(tree ? "success(list)" : "getDataTable(list)"), returns);
        }
    }

    private static GenTable table(String category) {
        GenTable table = new GenTable();
        table.setTableName("r04_template_record"); table.setTableComment("控制器模板回归记录");
        table.setTplCategory(category); table.setPackageName("com.fastbee.generated.r04." + category);
        table.setClassName(CLASS_NAME); table.setModuleName("r04"); table.setBusinessName(BUSINESS_NAME);
        table.setFunctionName("控制器模板回归记录"); table.setFunctionAuthor("R04隔离测试");
        table.setDataName("offline-fixture"); table.setOptions("{}");
        GenTableColumn primary = column("record_id", "recordId", "Long", "记录编号", true);
        List<GenTableColumn> columns = new ArrayList<>(List.of(primary, column("record_name", "recordName", "String", "记录名称", false)));
        table.setPkColumn(primary); table.setColumns(columns);
        if (GenConstants.TPL_TREE.equals(category)) {
            columns.add(column("parent_id", "parentId", "Long", "父记录编号", false));
            table.setOptions("{\"treeCode\":\"record_id\",\"treeParentCode\":\"parent_id\",\"treeName\":\"record_name\"}");
        }
        if (GenConstants.TPL_SUB.equals(category)) {
            GenTable child = new GenTable(); child.setClassName("TemplateRecordLine"); child.setTableName("r04_template_line");
            child.setFunctionName("回归明细"); child.setTplCategory(GenConstants.TPL_CRUD);
            child.setColumns(List.of(column("line_id", "lineId", "Long", "明细编号", true),
                    column("record_id", "recordId", "Long", "记录编号", false), column("line_name", "lineName", "String", "明细名称", false)));
            child.setPkColumn(child.getColumns().get(0)); table.setSubTable(child);
            table.setSubTableName(child.getTableName()); table.setSubTableFkName("record_id");
        }
        return table;
    }

    private static GenTableColumn column(String name, String field, String type, String comment, boolean primary) {
        GenTableColumn column = new GenTableColumn(); column.setColumnName(name); column.setJavaField(field);
        column.setJavaType(type); column.setColumnComment(comment); column.setColumnType("Long".equals(type) ? "bigint" : "varchar(64)");
        column.setIsPk(primary ? "1" : "0"); column.setIsIncrement(primary ? "1" : "0"); column.setIsList("1");
        column.setIsInsert("1"); column.setIsEdit("1"); column.setIsQuery("1"); column.setQueryType("EQ");
        column.setHtmlType("input"); column.setDictType(""); return column;
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
