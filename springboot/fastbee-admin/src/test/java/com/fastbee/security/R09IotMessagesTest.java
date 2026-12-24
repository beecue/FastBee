package com.fastbee.security;

import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.spring.SpringUtils;
import com.fastbee.data.controller.DeviceController;
import com.fastbee.data.controller.ProductController;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.DeviceJob;
import com.fastbee.iot.domain.Script;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.ProductMapper;
import com.fastbee.iot.model.ChangeProductStatusModel;
import com.fastbee.iot.ruleEngine.security.ScriptSecurityValidator;
import com.fastbee.iot.service.IDeviceService;
import com.fastbee.iot.service.IProductService;
import com.fastbee.iot.service.impl.DeviceServiceImpl;
import com.fastbee.iot.service.impl.ProductServiceImpl;
import com.fastbee.iot.service.impl.ScriptServiceImpl;
import com.fastbee.iot.service.impl.ThingsModelServiceImpl;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 描述：IoT语言、实际拒绝分支和原路由绑定的纯JVM回归，不启动应用或真实依赖。
 * 作者：bill
 * 时间：2026-12-11
 */
public class R09IotMessagesTest {
    private TestMessages messages;
    private final List<Locale> locales = List.of(Locale.SIMPLIFIED_CHINESE, Locale.US);
    @Before public void prepare() throws Exception { messages = new TestMessages(); }
    @After public void close() throws Exception { LocaleContextHolder.resetLocaleContext(); messages.close(); }
    private static void inject(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    @Test public void all24IotResourcesResolveAndPreserveBusinessArguments() throws Exception {
        for (Locale locale : locales) {
            LocaleContextHolder.setLocale(locale);
            try (var stream = getClass().getClassLoader().getResourceAsStream("i18n/messages_" + (locale.equals(Locale.US) ? "en_US" : "zh_CN") + ".properties")) {
                assertNotNull(stream); var bundle = new PropertyResourceBundle(new InputStreamReader(stream, StandardCharsets.UTF_8));
                var keys = bundle.keySet().stream().filter(key -> key.startsWith("r09.")).toList(); assertEquals(24, keys.size());
                for (String key : keys) { String value = MessageUtils.message(key, "原始-SERIAL-7", "CONTROLLED"); assertNotEquals(key, value); assertFalse(value.isBlank()); assertFalse(value.contains("{0}")); }
                for (String key : List.of("r09.device.serial.duplicate", "r09.script.missing", "r09.script.type.unsupported")) assertTrue(MessageUtils.message(key, "原始-SERIAL-7").contains("原始-SERIAL-7"));
            }
        }
    }
    @Test public void actualDeviceJobBeanValidationUsesCurrentLocale() {
        try (var validator = new LocalValidatorFactoryBean()) {
            validator.setValidationMessageSource(SpringUtils.getBean(MessageSource.class)); validator.afterPropertiesSet();
            for (Locale locale : locales) {
                LocaleContextHolder.setLocale(locale); var empty = new DeviceJob();
                var violations = validator.validate(empty); assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("jobName"))); assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("cronExpression")));
                var tooLong = new DeviceJob(); tooLong.setJobName("x".repeat(65)); tooLong.setCronExpression("x".repeat(256));
                for (var bean : List.of(empty, tooLong)) for (var violation : validator.validate(bean)) { assertFalse(violation.getMessage().startsWith("{")); if (locale.equals(Locale.US)) assertFalse(violation.getMessage().matches(".*[\\p{IsHan}].*")); }
            }
        }
    }
    @Test public void missingDeviceStillRejectsBeforePersistence() throws Exception {
        var service = new DeviceServiceImpl(); var mapper = mock(DeviceMapper.class); inject(service, "deviceMapper", mapper);
        var input = new Device(); input.setDeviceId(7L); input.setSerialNumber("原始-SERIAL-7");
        for (Locale locale : locales) { LocaleContextHolder.setLocale(locale); assertEquals(MessageUtils.message("r09.device.missing"), assertThrows(ServiceException.class, () -> service.updateDevice(input)).getMessage()); }
        verify(mapper, never()).updateDevice(any()); verify(mapper, never()).insertDevice(any());
    }
    @Test public void duplicateDeviceCreationReportsSerialInBothLanguages() throws Exception {
        var service = new DeviceServiceImpl();
        var mapper = mock(DeviceMapper.class);
        inject(service, "deviceMapper", mapper);
        var device = new Device();
        device.setSerialNumber("TESTSN123");
        when(mapper.selectDeviceBySerialNumber(device.getSerialNumber())).thenReturn(new Device());

        for (Locale locale : locales) {
            LocaleContextHolder.setLocale(locale);
            var error = assertThrows(ServiceException.class, () -> service.insertDevice(device));
            assertTrue(error.getMessage().contains(device.getSerialNumber()));
            assertTrue(error.getMessage().contains(Locale.US.equals(locale) ? "already exists" : "已经存在"));
        }
        verify(mapper, never()).insertDevice(any());
    }
    @Test public void duplicateDeviceSerialKeepsCodeDataAndOriginalSerial() throws Exception {
        var service = new DeviceServiceImpl(); var mapper = mock(DeviceMapper.class); inject(service, "deviceMapper", mapper);
        var previous = new Device(); previous.setSerialNumber("PREVIOUS"); var input = new Device(); input.setDeviceId(7L); input.setSerialNumber("原始-SERIAL-7");
        when(mapper.selectDeviceByDeviceId(7L)).thenReturn(previous); when(mapper.selectDeviceBySerialNumber(input.getSerialNumber())).thenReturn(new Device());
        for (Locale locale : locales) { LocaleContextHolder.setLocale(locale); var result = service.updateDevice(input); assertEquals(500, result.get("code")); assertEquals(0, result.get("data")); assertEquals(MessageUtils.message("r09.device.serial.duplicate", input.getSerialNumber()), result.get("msg")); }
        verify(mapper, never()).updateDevice(any());
    }
    @Test public void productWithoutThingsModelStillCannotPublish() throws Exception {
        var service = new ProductServiceImpl(); var mapper = mock(ProductMapper.class); inject(service, "productMapper", mapper);
        var input = new ChangeProductStatusModel(); input.setProductId(9L); input.setStatus(2); input.setDeviceType(1);
        for (Locale locale : locales) { LocaleContextHolder.setLocale(locale); var result = service.changeProductStatus(input); assertEquals(500, result.get("code")); assertEquals(MessageUtils.message("r09.product.publish.models.required"), result.get("msg")); }
        verify(mapper, never()).changeProductStatus(any());
    }
    @Test public void absentProductIdStillRejectsBeforeCacheAccess() {
        for (Locale locale : locales) { LocaleContextHolder.setLocale(locale); assertEquals(MessageUtils.message("r09.model.product.required"), assertThrows(ServiceException.class, () -> new ThingsModelServiceImpl().getCacheThingsModelByProductId(null)).getMessage()); }
    }
    @Test public void actualScriptValidationKeepsFalseAndTrueDataWithoutExecutingScript() throws Exception {
        var service = new ScriptServiceImpl(); var validator = mock(ScriptSecurityValidator.class); inject(service, "scriptSecurityValidator", validator);
        var input = new Script(); input.setScriptLanguage("groovy"); input.setScriptData("受控原始脚本文本");
        for (Locale locale : locales) {
            LocaleContextHolder.setLocale(locale); when(validator.validateLanguage("groovy")).thenReturn("CONTROLLED-REFUSAL");
            var rejected = service.validateScript(input); assertEquals(200, rejected.get("code")); assertEquals(false, rejected.get("data")); assertEquals(MessageUtils.message("r09.script.validation.failed", "CONTROLLED-REFUSAL"), rejected.get("msg"));
            when(validator.validateLanguage("groovy")).thenReturn(null); when(validator.validateScriptData(input.getScriptData())).thenReturn(null);
            var accepted = service.validateScript(input); assertEquals(200, accepted.get("code")); assertEquals(true, accepted.get("data")); assertEquals(MessageUtils.message("r09.script.validation.success"), accepted.get("msg")); assertEquals("受控原始脚本文本", input.getScriptData());
        }
    }
    @Test public void unsupportedScriptTypeStillRejectsBeforeCompilationAndStorage() throws Exception {
        var service = new ScriptServiceImpl(); var validator = mock(ScriptSecurityValidator.class); inject(service, "scriptSecurityValidator", validator);
        var method = ScriptServiceImpl.class.getDeclaredMethod("assertScriptSafe", Script.class); method.setAccessible(true);
        var input = new Script(); input.setScriptLanguage("groovy"); input.setScriptType("CONTROLLED-UNKNOWN"); input.setScriptData("受控脚本文本");
        for (Locale locale : locales) { LocaleContextHolder.setLocale(locale); var error = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> method.invoke(service, input)); assertEquals(MessageUtils.message("r09.script.type.unsupported", input.getScriptType()), error.getCause().getMessage()); }
        verify(validator, never()).validateScriptData(any());
    }
    @Test public void actualGeneratorControllerRetainsSuccessfulDataAndLocalizedMessage() throws Exception {
        var controller = new DeviceController(); var service = mock(IDeviceService.class); inject(controller, "deviceService", service); when(service.generationDeviceNum(1)).thenReturn("SERIAL-7");
        for (Locale locale : locales) { LocaleContextHolder.setLocale(locale); var result = controller.generatorDeviceNum(1); assertEquals(200, result.get("code")); assertEquals("SERIAL-7", result.get("data")); assertEquals(MessageUtils.message("operate.success"), result.get("msg")); }
    }
    @Test public void currentProductStatusCanonicalPathAndPayloadBindWithoutNewEndpoint() throws Exception {
        var controller = new ProductController(); var service = mock(IProductService.class); inject(controller, "productService", service);
        var field = ProductController.class.getDeclaredField("accessGuard"); field.setAccessible(true); field.set(controller, mock(field.getType()));
        when(service.changeProductStatus(any())).thenReturn(AjaxResult.success()); var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String payload = "{\"productId\":9,\"status\":2,\"deviceType\":1}";
        mvc.perform(put("/iot/product/status/").contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isNotFound());
        mvc.perform(put("/iot/product/status").contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk());
        var captured = ArgumentCaptor.forClass(ChangeProductStatusModel.class); verify(service).changeProductStatus(captured.capture()); assertEquals(Long.valueOf(9), captured.getValue().getProductId()); assertEquals(Integer.valueOf(2), captured.getValue().getStatus()); assertEquals(Integer.valueOf(1), captured.getValue().getDeviceType());
    }
}
