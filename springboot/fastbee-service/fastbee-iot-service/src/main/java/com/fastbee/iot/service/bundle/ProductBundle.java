package com.fastbee.iot.service.bundle;

import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.Product;
import com.fastbee.iot.domain.ThingsModel;

import java.util.List;
import java.util.Map;

/** 只在服务端流转的导入计划。响应只返回计数和产品 ID，避免回传生成的接入凭据。 */
public record ProductBundle(Product product, Long targetId, List<ThingsModel> models, List<Device> devices,
                     Map<String, String> identifiers) {

    static void require(boolean condition, String path, String code) {
        if (!condition) {
            throw new Invalid(path, code);
        }
    }

    public static final class Invalid extends RuntimeException {
        public final String path;
        public final String code;

        Invalid(String path, String code) {
            super(code);
            this.path = path;
            this.code = code;
        }
    }
}
