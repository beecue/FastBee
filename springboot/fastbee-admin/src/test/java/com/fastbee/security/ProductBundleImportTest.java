package com.fastbee.security;

import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.filter.RepeatableFilter;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import cn.dev33.satoken.exception.NotPermissionException;
import jakarta.servlet.ServletException;
import com.fastbee.data.controller.ProductBundleImportController;
import com.fastbee.iot.domain.Category;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.Product;
import com.fastbee.iot.domain.ThingsModel;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.DeviceUserMapper;
import com.fastbee.iot.mapper.ProductBundleMapper;
import com.fastbee.iot.service.IProductService;
import com.fastbee.iot.service.IThingsModelService;
import com.fastbee.iot.service.bundle.ProductBundle;
import com.fastbee.iot.service.bundle.ProductBundleImportService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

public class ProductBundleImportTest {
    private static final String NEW = "{\"product\":{\"productName\":\"温度计\"}}";
    private static final String APPEND = """
            {"targetProductId":0,"devices":[{"deviceName":"探头","serialNumber":"Dev-1"}]}
            """;
    private static final String ADD = "iot:product:add";
    private static final String CHILD = "iot:device:add";

    private final ProductBundleMapper mapper = mock(ProductBundleMapper.class);
    private final IProductService products = mock(IProductService.class);
    private final IThingsModelService thingsModels = mock(IThingsModelService.class);
    private final DeviceMapper devices = mock(DeviceMapper.class);
    private final DeviceUserMapper owners = mock(DeviceUserMapper.class);
    private final RedisCache cache = mock(RedisCache.class);
    private final ProductBundleImportService service = new ProductBundleImportService(mapper, products, thingsModels, devices, owners, cache);
    private final SysUser user = new SysUser();
    private final LoginUser login = new LoginUser(user, Set.of(ADD, CHILD));
    private final Product target = new Product();
    private ProductBundleImportController controller;

    @Before
    public void setup() {
        user.setUserId(88L);
        login.setUserId(88L);
        user.setUserName("tenant");
        target.setProductId(9L);
        target.setTenantId(88L);
        target.setTenantName("tenant");
        target.setProductName("测试产品");
        target.setStatus(1);
        target.setDeviceType(1);
        target.setDelFlag("0");
        Category category = new Category();
        category.setCategoryId(7L);
        category.setCategoryName("其他");
        when(mapper.category(isNull(), eq(88L), anyBoolean())).thenReturn(category);
        when(mapper.protocol(eq("JSON"), anyBoolean())).thenReturn("JSON");
        when(mapper.target(eq(9L), anyBoolean())).thenReturn(target);
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        controller = new ProductBundleImportController(service, source);
    }

    private MockMultipartFile file(String json) {
        return new MockMultipartFile("file", "bundle.json", "application/json", json.getBytes(StandardCharsets.UTF_8));
    }

    private String template(String kind) throws Exception {
        return new String(controller.template(kind).getBody(), StandardCharsets.UTF_8);
    }

    private void invalid(String source, String path, String code) {
        var failure = assertThrows(ProductBundle.Invalid.class, () -> service.importBundle(file(source), true, null, login));
        assertEquals(path, failure.path);
        assertEquals(code, failure.code);
    }

    @Test
    public void allTemplatesPreviewWithoutWrites() throws Exception {
        for (String kind : List.of("full", "product", "model", "device")) {
            boolean create = kind.equals("full") || kind.equals("product");
            var result = service.importBundle(file(template(kind)), true, create ? null : 9L, login);
            assertTrue(result.valid() && result.dryRun());
            assertEquals(create ? 1 : 0, result.productCount());
            assertEquals(kind.equals("model") || kind.equals("full") ? 1 : 0, result.thingsModelCount());
            assertEquals(kind.equals("device") || kind.equals("full") ? 1 : 0, result.deviceCount());
            assertEquals(!kind.equals("device"), result.requiresPublish());
        }
        assertTrue(new ObjectMapper().readTree(template("schema")).has("$defs"));
        assertEquals(400, controller.template("../full").getStatusCode().value());
        verify(mapper, never()).insertModels(any());
        verify(mapper, never()).target(anyLong(), eq(true));
        verifyNoInteractions(products, thingsModels, devices, owners, cache);
    }

    @Test
    public void strictSourceAndLimits() {
        assertTrue(service.importBundle(file("\uFEFF" + NEW), true, null, login).valid());
        invalid(NEW + " {}", "file", "json");
        invalid(NEW.replace("温度计\"", "温度计\",\"productName\":\"other\""), "file", "json");
        invalid(NEW.replace("温度计\"", "温度计\",\"tenantId\":1"), "product.tenantId", "unknown");
        invalid(APPEND, "targetProductId", "target");
        invalid("{\"targetProductId\":1,\"devices\":[]}", "targetProductId", "empty");
        invalid(APPEND.replace(":0,", ":9,").replace("Dev-1\"", "Dev-1\",\"productId\":3"),
                "devices[0].productId", "unknown");
        invalid("{\"targetProductId\":9,\"devices\":[" + "{},".repeat(500) + "{}]}", "devices", "limit");
        assertThrows(ProductBundle.Invalid.class, () -> service.importBundle(file(NEW), true, 9L, login));
        for (byte[] bytes : List.of(new byte[5242881], new byte[]{(byte) 0xc0, (byte) 0x80})) {
            assertThrows(ProductBundle.Invalid.class, () -> service.importBundle(
                    new MockMultipartFile("file", "data.json", null, bytes), true, null, login));
        }
        verifyNoInteractions(products, thingsModels, devices, owners, cache);
    }

    @Test
    public void nestedDefinitionsShareIdentifiersAndLimits() {
        String source = """
            {"targetProductId":9,"thingsModels":[{"identifier":"sensor","modelName":"传感器","type":1,"datatype":"array",
             "specs":{"type":"array","arrayType":"object","arrayCount":1000,"params":[
              {"id":"temp","name":"温度","datatype":{"type":"integer","min":-20,"step":1}},
              {"id":"humidity","name":"湿度","datatype":{"type":"decimal"}}]}}]}
            """;
        assertTrue(service.importBundle(file(source), true, null, login).valid());
        invalid(source.replace("humidity", "TEMP"), "thingsModels[0].specs.params[1].id", "duplicate");
        invalid(source.replace("\"step\":1", "\"step\":0"), "thingsModels[0].specs.params[0].datatype", "range");
        invalid(source.replace("\"step\":1", "\"userId\":1"), "thingsModels[0].specs.params[0].datatype.userId", "unknown");
        invalid(source.replace("]}}]", ",{\"id\":\"third\",\"name\":\"标志\",\"datatype\":{\"type\":\"bool\"}}]}}]"),
                "thingsModels[0].specs", "limit");
        ThingsModel existing = new ThingsModel();
        existing.setIdentifier("other");
        existing.setSpecs("{\"params\":[{\"id\":\"Temp\"}]}");
        when(mapper.models(9L, false)).thenReturn(List.of(existing));
        invalid(source, "thingsModels[0].specs.params[0].id", "duplicate");
    }

    @Test
    public void permissionsAreCumulativeAndSharedProductsAreReadOnly() throws Exception {
        for (String permission : List.of(ADD, CHILD)) {
            login.setPermissions(Set.of(permission));
            assertEquals("denied", assertThrows(ProductBundle.Invalid.class, () ->
                    service.importBundle(file(template("full")), true, null, login)).code);
        }
        login.setPermissions(Set.of(CHILD));
        assertTrue(service.importBundle(file(APPEND), true, 9L, login).valid());
        target.setStatus(0);
        assertTrue(service.importBundle(file(template("model")), true, 9L, login).valid());
        target.setStatus(2);
        assertEquals("published", assertThrows(ProductBundle.Invalid.class, () ->
                service.importBundle(file(template("model")), true, 9L, login)).code);
        target.setTenantId(33L);
        target.setIsSys(1);
        assertEquals("access", assertThrows(ProductBundle.Invalid.class, () ->
                service.importBundle(file(APPEND), false, 9L, login)).code);
        verifyNoInteractions(products, thingsModels, devices, owners, cache);
    }

    @Test
    public void submissionRepeatsChecksUnderLockAndDoesNotClaimSipReservations() {
        String source = APPEND.replace(":0,", ":9,");
        assertTrue(service.importBundle(file(source), true, null, login).valid());
        when(mapper.existingSerials(List.of("Dev-1"))).thenReturn(List.of("DEV-1")).thenReturn(List.of());
        assertEquals("duplicate", assertThrows(ProductBundle.Invalid.class, () ->
                service.importBundle(file(source), false, null, login)).code);
        verify(mapper).target(9L, true);
        when(mapper.bindings(anyList(), eq(false))).thenReturn(List.of(
                new DeviceMapper.SipBinding(1L, "Dev-1", "01", 9L, 88L, 88L, "0")));
        invalid(source, "devices[0].serialNumber", "binding");
        target.setDeviceType(3);
        invalid(source, "devices", "video");
        target.setStatus(2);
        invalid(source, "devices[0].serialNumber", "videoSerial");
        verifyNoInteractions(products, thingsModels, devices, owners, cache);
    }

    @Test
    public void generatedCredentialsNeverReturnAndCachesWaitForCommit() throws Exception {
        when(products.insertProduct(any())).thenAnswer(call -> {
            Product product = call.getArgument(0);
            assertEquals(Long.valueOf(7), product.getCategoryId());
            assertEquals(Integer.valueOf(1), product.getStatus());
            assertEquals("MQTT", product.getTransport());
            target.setMqttPassword("generated-secret");
            return target;
        });
        when(mapper.insertModels(anyList())).thenReturn(1);
        when(thingsModels.updateProductModelSnapshot(9L)).thenReturn(true);
        when(devices.insertDevice(any())).thenAnswer(call -> {
            Device item = call.getArgument(0);
            assertEquals(Long.valueOf(9), item.getProductId());
            assertEquals(Long.valueOf(88), item.getTenantId());
            assertEquals(Integer.valueOf(1), item.getIsShadow());
            assertEquals(Integer.valueOf(1), item.getLocationWay());
            item.setDeviceId(17L);
            return 1;
        });
        when(owners.insertDeviceUserList(anyList())).thenReturn(1);
        TransactionSynchronizationManager.initSynchronization();
        try {
            var result = service.importBundle(file(template("full")), false, null, login);
            assertEquals(Long.valueOf(9), result.productId());
            assertFalse(new ObjectMapper().writeValueAsString(result).contains("generated-secret"));
            verify(owners).insertDeviceUserList(argThat(rows -> rows.size() == 1
                    && rows.get(0).getDeviceId() == 17L && rows.get(0).getUserId() == 88L && rows.get(0).getIsOwner() == 1));
            verifyNoInteractions(cache);
            var hooks = TransactionSynchronizationManager.getSynchronizations();
            assertEquals(1, hooks.size());
            hooks.get(0).afterCommit();
            verify(cache).deleteObject(anyList());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    public void concurrentSerialConflictEscapesTransaction() throws Exception {
        var tx = ProductBundleImportService.class.getMethod("importBundle", MultipartFile.class, boolean.class,
                Long.class, LoginUser.class).getAnnotation(Transactional.class);
        assertNotNull(tx);
        when(devices.insertDevice(any())).thenThrow(new DuplicateKeyException("sensitive"));
        var failed = assertThrows(ProductBundle.Invalid.class, () -> service.importBundle(file(APPEND), false, 9L, login));
        assertEquals("devices[0].serialNumber", failed.path);
        assertEquals("duplicate", failed.code);
        verifyNoInteractions(owners, cache);
    }

    @Test
    public void controllerUsesStructuredLocalizedFailuresAndDeniesMissingPermission() {
        try {
            TestSaToken.bind(login);
            for (boolean preview : List.of(true, false)) {
                var reply = controller.importBundle(file(APPEND), preview, null);
                assertEquals(preview ? 200 : 500, reply.get("code"));
                var result = (ProductBundleImportService.Result) reply.get("data");
                assertFalse(result.valid());
                assertEquals("targetProductId", result.errors().get(0).path());
                assertFalse(result.errors().get(0).message().isBlank());
            }
            login.setPermissions(Set.of(ADD));
            assertEquals(403, controller.importBundle(file(APPEND), true, 9L).get("code"));
        } finally {
            TestSaToken.clear();
        }
    }

    @Test
    public void mvcBindsFileParametersAndPreservesStructuredErrors() throws Exception {
        String url = "/iot/product/importBundle";
        var mvc = MockMvcBuilders.standaloneSetup(controller).addFilters(new RepeatableFilter())
                .addInterceptors(new SessionPermissionInterceptor()).build();
        var json = new ObjectMapper();
        try {
            TestSaToken.bind(login);
            var download = mvc.perform(get(url + "/template").param("kind", "device")).andReturn().getResponse();
            assertEquals(200, download.getStatus());
            assertTrue(download.getHeader("Content-Disposition").contains("product-bundle-device.json"));
            var content = download.getContentAsByteArray();
            assertEquals(0, json.readTree(content).get("targetProductId").asInt(-1));
            var preview = mvc.perform(multipart(url).file("file", content).param("dryRun", "true")
                    .param("targetProductId", "9")).andReturn().getResponse();
            // 未提供 .json 文件名时也走统一的字段错误响应。
            assertEquals("application/json", preview.getContentType());
            assertEquals("file", json.readTree(preview.getContentAsByteArray()).at("/data/errors/0/path").asText());
            var upload = new MockMultipartFile("file", "device.json", "application/json", content);
            var success = mvc.perform(multipart(url).file(upload).param("dryRun", "true")
                    .param("targetProductId", "9")).andReturn().getResponse();
            var checked = json.readTree(success.getContentAsByteArray());
            assertEquals(200, checked.path("code").intValue());
            assertTrue(checked.at("/data/dryRun").booleanValue());
            assertTrue(checked.at("/data/valid").booleanValue());
            assertEquals(9, checked.at("/data/productId").asLong());
            assertEquals(1, checked.at("/data/deviceCount").intValue());
            var failed = mvc.perform(multipart(url).file(upload)).andReturn().getResponse();
            var response = json.readTree(failed.getContentAsByteArray());
            assertEquals(500, response.get("code").asInt());
            assertEquals("targetProductId", response.at("/data/errors/0/path").asText());
            login.setPermissions(Set.of(ADD));
            var missingChild = mvc.perform(multipart(url).file(upload).param("dryRun", "true")
                    .param("targetProductId", "9")).andReturn().getResponse();
            assertEquals(403, json.readTree(missingChild.getContentAsByteArray()).get("code").intValue());
            login.setPermissions(Set.of("iot:product:list"));
            var denied = assertThrows(ServletException.class, () -> mvc.perform(get(url + "/template")));
            assertTrue(denied.getCause() instanceof NotPermissionException);
            denied = assertThrows(ServletException.class, () -> mvc.perform(multipart(url).file(upload)));
            assertTrue(denied.getCause() instanceof NotPermissionException);
        } finally {
            TestSaToken.clear();
        }
        verifyNoInteractions(products, thingsModels, devices, owners, cache);
    }

    @Test
    public void enforcesCategoryProtocolAndNestedFieldAllowLists() {
        invalid("{\"product\":{\"productName\":\"测试\",\"categoryId\":88}}", "product.categoryId", "category");
        invalid("{\"product\":{\"productName\":\"测试\",\"protocolCode\":\"EXTERNAL\"}}", "product.protocolCode", "protocol");
        invalid("{\"product\":{\"productName\":\"测试\",\"mqttSecret\":\"forbidden\"}}", "product.mqttSecret", "unknown");
        invalid("{\"product\":{\"productName\":\"测试\",\"firmwareType\":1}}", "product.firmwareType", "unsupported");
        invalid("""
            {"targetProductId":9,"thingsModels":[{"modelName":"开关","identifier":"state","type":1,"datatype":"enum",
              "specs":{"type":"enum","enumList":[{"value":0,"text":"关"},{"value":"0","text":"开"}]}}]}
            """, "thingsModels[0].specs.enumList[1].value", "duplicate");
        verifyNoInteractions(products, thingsModels, devices, owners, cache);
    }

    @Test
    public void reservedVideoSerialMustBelongToThisProductAndUser() {
        String serial = "34020000001320000001";
        String source = APPEND.replace(":0,", ":9,").replace("Dev-1", serial);
        target.setStatus(2);
        target.setDeviceType(3);
        var own = new DeviceMapper.SipBinding(1L, serial, "channel", 9L, 88L, 88L, "0");
        var other = new DeviceMapper.SipBinding(2L, serial, "channel", 9L, 88L, 44L, "0");
        when(mapper.bindings(anyList(), eq(false))).thenReturn(List.of(own)).thenReturn(List.of(other))
                .thenReturn(List.of(own, own));
        assertTrue(service.importBundle(file(source), true, null, login).valid());
        invalid(source, "devices[0].serialNumber", "binding");
        invalid(source, "devices[0].serialNumber", "binding");
        verifyNoInteractions(products, thingsModels, devices, owners, cache);
    }
}
