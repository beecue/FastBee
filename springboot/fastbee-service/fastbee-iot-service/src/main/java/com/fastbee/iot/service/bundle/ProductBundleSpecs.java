package com.fastbee.iot.service.bundle;

import com.fastbee.iot.domain.ThingsModel;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static com.fastbee.iot.service.bundle.ProductBundle.require;
import static com.fastbee.iot.service.bundle.ProductBundleParser.*;

/** 开源版用一条父定义保存对象和数组。子标识与顶层标识共用设备影子命名空间。 */
final class ProductBundleSpecs {
    private ProductBundleSpecs() {
    }

    static int validate(JsonNode specs, ThingsModel model, String path, Map<String, String> ids) {
        register(ids, model.getIdentifier(), path + ".identifier");
        String type = model.getDatatype();
        String base = path + ".specs";
        require(specs != null && specs.isObject() && type.equals(specs.path("type").textValue()), base + ".type", "definition");
        int count = 1;
        boolean object = "object".equals(type);
        if ("array".equals(type)) {
            fields(specs, base, "type", "arrayType", "arrayCount", "arrayIndex", "params");
            String itemType = specs.path("arrayType").asText("");
            require(Set.of("integer", "decimal", "string", "object").contains(itemType), base + ".arrayType", "definition");
            count = integer(specs, base, "arrayCount", 1, 1000, null);
            if (specs.has("arrayIndex")) {
                JsonNode indexes = specs.get("arrayIndex");
                require(indexes.isArray() && indexes.size() == count, base + ".arrayIndex", "definition");
                for (int i = 0; i < count; i++) {
                    JsonNode index = indexes.get(i);
                    require(index.isIntegralNumber() && index.canConvertToInt() && index.intValue() == i,
                            base + ".arrayIndex[" + i + "]", "index");
                }
            }
            object = "object".equals(itemType);
            require(object || !specs.has("params"), base + ".params", "definition");
        } else if (object) {
            fields(specs, base, "type", "params");
        } else {
            scalar(specs, base);
        }
        if (object) {
            JsonNode params = specs.path("params");
            require(params.isArray() && !params.isEmpty() && params.size() <= 128, base + ".params", "definition");
            for (int i = 0; i < params.size(); i++) {
                String paramPath = base + ".params[" + i + "]";
                JsonNode param = params.get(i);
                fields(param, paramPath, "id", "name", "datatype", "isChart", "isMonitor", "isHistory",
                        "isReadonly", "isSharePerm", "isApp");
                String id = text(param, paramPath, "id", 32, true);
                register(ids, id, paramPath + ".id");
                ObjectNode normalized = (ObjectNode) param;
                normalized.put("id", id);
                normalized.put("name", text(param, paramPath, "name", 64, true));
                for (String flag : new String[]{"isChart", "isMonitor", "isHistory", "isReadonly", "isSharePerm", "isApp"}) {
                    integer(param, paramPath, flag, 0, 1, 0);
                }
                scalar(param.path("datatype"), paramPath + ".datatype");
            }
            count *= params.size();
        }
        model.setSpecs(specs.toString());
        return count;
    }

    private static void scalar(JsonNode node, String path) {
        require(node.isObject(), path, "definition");
        node.properties().forEach(entry -> require(!entry.getValue().isNull(), path + "." + entry.getKey(), "value"));
        String type = node.path("type").asText("");
        switch (type) {
            case "integer", "decimal" -> {
                fields(node, path, "type", "min", "max", "step", "unit", "precision");
                BigDecimal min = number(node, path, "min", "0");
                BigDecimal max = number(node, path, "max", "100");
                BigDecimal step = number(node, path, "step", "1");
                require(min.compareTo(max) <= 0 && step.signum() > 0, path, "range");
                integer(node, path, "precision", 0, 32, 0);
                text(node, path, "unit", 64, false);
            }
            case "bool" -> {
                fields(node, path, "type", "trueText", "falseText", "showWay");
                for (String field : new String[]{"trueText", "falseText", "showWay"}) {
                    text(node, path, field, 64, false);
                }
            }
            case "string" -> {
                fields(node, path, "type", "maxLength");
                integer(node, path, "maxLength", 1, 65536, 1024);
            }
            case "enum" -> {
                fields(node, path, "type", "enumList");
                JsonNode options = node.path("enumList");
                require(options.isArray() && !options.isEmpty(), path + ".enumList", "definition");
                Set<String> values = new HashSet<>();
                for (int i = 0; i < options.size(); i++) {
                    JsonNode option = options.get(i);
                    String optionPath = path + ".enumList[" + i + "]";
                    fields(option, optionPath, "value", "text");
                    text(option, optionPath, "text", 64, true);
                    JsonNode value = option.path("value");
                    require((value.isNumber() || value.isTextual()) && !value.asText().isBlank()
                            && value.asText().length() <= 64, optionPath + ".value", "value");
                    require(values.add(value.asText().strip()), optionPath + ".value", "duplicate");
                }
            }
            default -> throw new ProductBundle.Invalid(path + ".type", "definition");
        }
    }

    private static BigDecimal number(JsonNode node, String path, String field, String fallback) {
        String value = node.path(field).asText(fallback);
        try {
            require(value.length() <= 64 && !node.path(field).isContainerNode(), path + "." + field, "range");
            BigDecimal number = new BigDecimal(value).stripTrailingZeros();
            require(Math.abs((long) number.scale()) <= 64
                    && (!"integer".equals(node.path("type").asText()) || number.scale() <= 0), path + "." + field, "range");
            return number;
        } catch (NumberFormatException | ArithmeticException ex) {
            throw new ProductBundle.Invalid(path + "." + field, "range");
        }
    }

    private static void register(Map<String, String> ids, String id, String path) {
        require(id.matches("[A-Za-z_][A-Za-z0-9_]{0,31}") && !key(id).matches("array_[0-9]+_.*"), path, "identifier");
        require(ids.putIfAbsent(key(id), path) == null, path, "duplicate");
    }

    static void checkExisting(ThingsModel model, Map<String, String> incoming) {
        checkId(model.getIdentifier(), incoming);
        if (model.getSpecs() == null) {
            return;
        }
        try {
            JsonNode root = JSON.readTree(model.getSpecs());
            for (JsonNode param : root.path("params")) {
                checkId(param.path("id").asText(""), incoming);
            }
        } catch (JsonProcessingException ex) {
            throw new ProductBundle.Invalid("thingsModels", "existing");
        }
    }

    private static void checkId(String id, Map<String, String> incoming) {
        String path = incoming.get(key(id));
        require(path == null, path, "duplicate");
    }
}
