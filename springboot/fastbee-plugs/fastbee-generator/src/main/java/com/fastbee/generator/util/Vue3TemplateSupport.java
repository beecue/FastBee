package com.fastbee.generator.util;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONWriter;
import com.fastbee.generator.domain.GenTable;
import com.fastbee.generator.domain.GenTableColumn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 描述：把既有生成字段元数据映射为当前Vue3表单、查询、字典与类型合同。
 * 作者：bill
 * 时间：2026-12-11
 */
public class Vue3TemplateSupport {
    public String js(Object value) { return JSON.toJSONString(value, JSONWriter.Feature.BrowserSecure); }

    /** 业务注释作为原文数据保留，JSON转义后进入TS，避免进入模板表达式。 */
    public String fields(GenTable table) {
        List<Map<String, Object>> fields = new ArrayList<>();
        JSONObject options = table.getOptions() == null ? new JSONObject() : JSON.parseObject(table.getOptions());
        for (GenTableColumn column : table.getColumns()) {
            boolean parent = table.isTree() && column.getColumnName().equals(options.getString("treeParentCode"));
            if ((!column.isInsert() && !column.isEdit()) || (column.isPk() && column.isIncrement()) || (!parent && table.isSuperColumn(column.getJavaField()))) continue;
            Map<String, Object> field = descriptor(column);
            field.put("required", column.isRequired());
            if (parent) field.put("kind", "tree");
            fields.add(field);
        }
        return js(fields);
    }

    public String queries(GenTable table) {
        List<Map<String, Object>> fields = new ArrayList<>();
        for (GenTableColumn column : table.getColumns()) {
            if (!column.isQuery() || table.isSuperColumn(column.getJavaField())) continue;
            Map<String, Object> field = descriptor(column);
            if ("BETWEEN".equals(column.getQueryType())) field.put("kind", "dateRange");
            fields.add(field);
        }
        return js(fields);
    }

    public String columns(GenTable table) {
        List<Map<String, Object>> columns = new ArrayList<>();
        for (GenTableColumn column : table.getColumns()) {
            if (!column.isList()) continue;
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("key", column.getJavaField()); value.put("label", column.getColumnComment()); value.put("rawLabel", true);
            if (column.getDictType() != null && !column.getDictType().isBlank()) value.put("dict", column.getDictType());
            if ("imageUpload".equals(column.getHtmlType())) value.put("kind", "image");
            columns.add(value);
        }
        return js(columns);
    }

    public String between(GenTable table) {
        List<Map<String, String>> fields = new ArrayList<>();
        for (GenTableColumn column : table.getColumns()) if (column.isQuery() && "BETWEEN".equals(column.getQueryType())) fields.add(Map.of("field", column.getJavaField(), "begin", "begin" + column.getCapJavaField(), "end", "end" + column.getCapJavaField()));
        return js(fields);
    }

    public String checkboxFields(GenTable table) { return js(table.getColumns().stream().filter(column -> "checkbox".equals(column.getHtmlType())).map(GenTableColumn::getJavaField).toList()); }
    public String dicts(GenTable table) { List<String> types = new ArrayList<>(); for (GenTableColumn column : table.getColumns()) if (column.getDictType() != null && !column.getDictType().isBlank()) types.add(column.getDictType()); if (table.getSubTable() != null) for (GenTableColumn column : table.getSubTable().getColumns()) if (column.getDictType() != null && !column.getDictType().isBlank()) types.add(column.getDictType()); return js(types.stream().distinct().toList()); }
    public String type(GenTableColumn column) { return switch (column.getJavaType()) { case "Long", "Integer", "BigDecimal", "Double", "Float" -> "number | string"; case "Boolean", "boolean" -> "boolean"; default -> "string"; }; }

    private Map<String, Object> descriptor(GenTableColumn column) {
        Map<String, Object> value = new LinkedHashMap<>(); value.put("key", column.getJavaField()); value.put("label", column.getColumnComment()); value.put("rawLabel", true);
        String htmlType = column.getHtmlType() == null ? "input" : column.getHtmlType();
        value.put("kind", switch (htmlType) { case "textarea" -> "textarea"; case "select", "radio", "checkbox" -> "select"; case "datetime" -> "date"; case "imageUpload" -> "image"; case "fileUpload" -> "upload"; case "editor" -> "rich"; default -> "text"; });
        if ("checkbox".equals(htmlType)) { value.put("multiple", true); value.put("storage", "comma"); }
        if (column.getDictType() != null && !column.getDictType().isBlank()) {
            value.put("dict", column.getDictType());
            value.put("valueType", List.of("Integer", "Long", "Double", "Float", "BigDecimal", "int", "long", "double", "float").contains(column.getJavaType()) ? "number" : "string");
        }
        return value;
    }
}
