package com.fastbee.iot.service.bundle;

import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.Product;
import com.fastbee.iot.domain.ThingsModel;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.fastbee.iot.service.bundle.ProductBundle.require;

/** 仅从白名单字段构建业务对象。预检和写入都读取上传的原始字节，不信任前端的解析结果。 */
final class ProductBundleParser {
    private static final int LIMIT = 5 * 1024 * 1024;
    static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(32)
                    .maxNameLength(256).maxStringLength(65536).maxNumberLength(64).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private ProductBundleParser() {
    }

    static ProductBundle parse(MultipartFile file, Long override) {
        JsonNode root = read(file);
        fields(root, "", "_instructions", "product", "targetProductId", "thingsModels", "devices");
        boolean create = root.hasNonNull("product");
        JsonNode target = root.path("targetProductId");
        if (root.hasNonNull("targetProductId")) {
            require(target.isIntegralNumber() && target.canConvertToLong() && target.longValue() >= 0,
                    "targetProductId", "target");
        }
        Long id = override != null ? override : (root.hasNonNull("targetProductId") ? target.longValue() : null);
        require(create ? id == null : id != null && id > 0, "targetProductId", "target");
        Product product = create ? product(root.get("product")) : null;
        int location = create ? integer(root.get("product"), "product", "locationWay", 1, 3, 1) : 1;

        JsonNode definitions = list(root, "thingsModels", 200);
        JsonNode entries = list(root, "devices", 500);
        require(create || !definitions.isEmpty() || !entries.isEmpty(), "targetProductId", "empty");
        List<ThingsModel> models = new ArrayList<>();
        Map<String, String> identifiers = new LinkedHashMap<>();
        int expanded = 0;
        for (int i = 0; i < definitions.size(); i++) {
            String path = "thingsModels[" + i + "]";
            JsonNode item = definitions.get(i);
            ThingsModel model = model(item, path);
            expanded += ProductBundleSpecs.validate(item.get("specs"), model, path, identifiers);
            require(expanded <= 2000, path + ".specs", "limit");
            models.add(model);
        }
        List<Device> devices = new ArrayList<>();
        Set<String> serials = new HashSet<>();
        for (int i = 0; i < entries.size(); i++) {
            String path = "devices[" + i + "]";
            JsonNode item = entries.get(i);
            fields(item, path, "deviceName", "serialNumber", "remark");
            Device device = new Device();
            device.setDeviceName(text(item, path, "deviceName", 64, true));
            String serial = text(item, path, "serialNumber", 64, true);
            require(serial.matches("[A-Za-z0-9._:-]+"), path + ".serialNumber", "serial");
            require(serials.add(key(serial)), path + ".serialNumber", "duplicate");
            device.setSerialNumber(serial);
            device.setLocationWay(location);
            device.setRemark(text(item, path, "remark", 500, false));
            devices.add(device);
        }
        return new ProductBundle(product, id, models, devices, identifiers);
    }

    private static JsonNode read(MultipartFile file) {
        require(file != null && !file.isEmpty() && file.getOriginalFilename() != null
                && key(file.getOriginalFilename()).endsWith(".json") && file.getSize() <= LIMIT, "file", "file");
        try (InputStream input = file.getInputStream()) {
            byte[] bytes = input.readNBytes(LIMIT + 1);
            require(bytes.length <= LIMIT, "file", "file");
            String source = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return JSON.readTree(source.startsWith("\uFEFF") ? source.substring(1) : source);
        } catch (IOException ex) {
            throw new ProductBundle.Invalid("file", "json");
        }
    }

    private static Product product(JsonNode node) {
        String path = "product";
        fields(node, path, "productName", "categoryId", "deviceType", "protocolCode", "transport",
                "networkMethod", "vertificateMethod", "locationWay", "firmwareType", "remark");
        Product product = new Product();
        product.setProductName(text(node, path, "productName", 64, true));
        if (node.hasNonNull("categoryId")) {
            JsonNode category = node.get("categoryId");
            require(category.isIntegralNumber() && category.canConvertToLong() && category.longValue() >= 0,
                    "product.categoryId", "category");
            if (category.longValue() > 0) {
                product.setCategoryId(category.longValue());
            }
        }
        int type = integer(node, path, "deviceType", 1, 3, 1);
        product.setDeviceType(type);
        String protocol = text(node, path, "protocolCode", 60, false);
        String transport = text(node, path, "transport", 16, false);
        product.setProtocolCode(protocol == null ? "JSON" : protocol);
        product.setTransport(transport == null ? (type == 3 ? "GB28181" : "MQTT") : transport);
        require(type == 3 ? "GB28181".equals(product.getTransport())
                : Set.of("MQTT", "TCP", "UDP").contains(product.getTransport()), "product.transport", "transport");
        require(!"MODBUS-RTU".equalsIgnoreCase(protocol) || type == 2, "product.deviceType", "gateway");
        product.setNetworkMethod(integer(node, path, "networkMethod", 1, 4, 1));
        product.setVertificateMethod(integer(node, path, "vertificateMethod", 1, 3, 1));
        compatibility(node, path, "firmwareType", 2);
        product.setRemark(text(node, path, "remark", 500, false));
        product.setStatus(1);
        product.setIsAuthorize(0);
        product.setDelFlag("0");
        return product;
    }

    private static ThingsModel model(JsonNode node, String path) {
        fields(node, path, "identifier", "modelName", "type", "datatype", "specs", "isChart", "isMonitor",
                "isHistory", "isReadonly", "isSharePerm", "isApp", "modelNameEnUs", "remark");
        ThingsModel model = new ThingsModel();
        model.setIdentifier(text(node, path, "identifier", 32, true));
        model.setModelName(text(node, path, "modelName", 64, true));
        model.setType(integer(node, path, "type", 1, 3, null));
        model.setDatatype(text(node, path, "datatype", 32, true));
        model.setIsChart(integer(node, path, "isChart", 0, 1, 0));
        model.setIsMonitor(integer(node, path, "isMonitor", 0, 1, 0));
        model.setIsHistory(integer(node, path, "isHistory", 0, 1, 0));
        model.setIsReadonly(integer(node, path, "isReadonly", 0, 1, 0));
        model.setIsSharePerm(integer(node, path, "isSharePerm", 0, 1, 0));
        model.setRemark(text(node, path, "remark", 500, false));
        compatibility(node, path, "isApp", 0);
        String translation = text(node, path, "modelNameEnUs", 64, false);
        require(translation == null || translation.equals(model.getIdentifier()), path + ".modelNameEnUs", "unsupported");
        return model;
    }

    // 开源版没有对应列。兼容模板默认值，遇到实际配置则明确报错，避免静默丢失。
    static void compatibility(JsonNode node, String path, String field, int defaultValue) {
        if (node.hasNonNull(field)) {
            JsonNode value = node.get(field);
            require(value.isIntegralNumber() && value.canConvertToInt() && value.intValue() == defaultValue,
                    path + "." + field, "unsupported");
        }
    }

    static void fields(JsonNode node, String path, String... allowed) {
        require(node != null && node.isObject(), path.isEmpty() ? "file" : path, "object");
        Set<String> keys = Set.of(allowed);
        node.fieldNames().forEachRemaining(name -> {
            String field = name.matches("[A-Za-z0-9_]{1,64}") ? name : "?";
            require(keys.contains(name), path.isEmpty() ? field : path + "." + field, "unknown");
        });
    }

    private static JsonNode list(JsonNode node, String field, int max) {
        if (!node.hasNonNull(field)) {
            return JsonNodeFactory.instance.arrayNode();
        }
        JsonNode value = node.get(field);
        require(value.isArray(), field, "array");
        require(value.size() <= max, field, "limit");
        return value;
    }

    static String text(JsonNode node, String path, String field, int max, boolean mandatory) {
        String name = path + "." + field;
        if (!node.hasNonNull(field)) {
            require(!mandatory, name, "required");
            return null;
        }
        JsonNode value = node.get(field);
        require(value.isTextual(), name, "value");
        String result = value.textValue().strip();
        require(!mandatory || !result.isEmpty(), name, "required");
        require(result.length() <= max && result.indexOf('\0') < 0, name, "value");
        return result.isEmpty() ? null : result;
    }

    static int integer(JsonNode node, String path, String field, int min, int max, Integer fallback) {
        String name = path + "." + field;
        if (!node.hasNonNull(field)) {
            require(fallback != null, name, "required");
            return fallback;
        }
        JsonNode value = node.get(field);
        require(value.isIntegralNumber() && value.canConvertToInt()
                && value.intValue() >= min && value.intValue() <= max, name, "value");
        return value.intValue();
    }

    static String key(String value) {
        return value.toLowerCase(Locale.ROOT);
    }
}
