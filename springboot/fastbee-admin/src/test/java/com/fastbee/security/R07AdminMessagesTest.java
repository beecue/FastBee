package com.fastbee.security;

import com.fastbee.common.core.domain.entity.SysRole;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.spring.SpringUtils;
import com.fastbee.generator.domain.GenTable;
import com.fastbee.quartz.controller.SysJobController;
import com.fastbee.quartz.domain.SysJob;
import com.fastbee.quartz.service.ISysJobService;
import com.fastbee.system.domain.SysConfig;
import com.fastbee.system.domain.SysNotice;
import com.fastbee.system.domain.SysPost;
import com.fastbee.system.mapper.SysUserMapper;
import com.fastbee.system.service.impl.SysRoleServiceImpl;
import com.fastbee.system.service.impl.SysUserServiceImpl;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/**
 * 描述：系统组实际文案、Bean校验及拒绝分支的纯JVM回归，不启动应用或连接真实系统。
 * 作者：bill
 * 时间：2026-12-11
 */
public class R07AdminMessagesTest {
    private TestMessages messages;
    @Before public void prepare() throws Exception { messages = new TestMessages(); }
    @After public void close() throws Exception { LocaleContextHolder.resetLocaleContext(); messages.close(); }

    @Test public void allR07ResourcesResolveInBothLanguagesWithoutChangingArguments() throws Exception {
        var loader = getClass().getClassLoader();
        for (String language : List.of("zh_CN", "en_US")) {
            try (var input = loader.getResourceAsStream("i18n/messages_" + language + ".properties")) {
                assertNotNull(input);
                var bundle = new PropertyResourceBundle(new java.io.InputStreamReader(input, StandardCharsets.UTF_8));
                LocaleContextHolder.setLocale(language.equals("zh_CN") ? Locale.SIMPLIFIED_CHINESE : Locale.US);
                var keys = bundle.keySet().stream().filter(key -> key.startsWith("r07.")).toList();
                assertEquals(62, keys.size());
                for (String key : keys) {
                    String value = MessageUtils.message(key, "META-7", "DATA-9");
                    assertNotEquals(key, value); assertFalse(value.isBlank()); assertFalse(value.contains("{0}"));
                }
                assertTrue(MessageUtils.message("r07.user.import.added", 7, "原始账号").contains("原始账号"));
            }
        }
    }

    @Test public void actualBeanValidationUsesCurrentRequestLocale() {
        try (var validator = new LocalValidatorFactoryBean()) {
            validator.setValidationMessageSource(SpringUtils.getBean(MessageSource.class)); validator.afterPropertiesSet();
            for (Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.US)) {
                LocaleContextHolder.setLocale(locale);
                for (Object bean : List.of(new SysConfig(), new SysNotice(), new SysPost(), new SysJob(), new GenTable())) {
                    var violations = validator.validate(bean); assertFalse(bean.getClass().getName(), violations.isEmpty());
                    for (var violation : violations) { assertFalse(violation.getMessage().startsWith("{")); if (locale.equals(Locale.US)) assertFalse(violation.getMessage(), violation.getMessage().matches(".*[\\p{IsHan}].*")); }
                }
            }
        }
    }

    @Test public void protectedAdministratorWritesStillRejectInBothLanguages() {
        SysUser user = new SysUser(); user.setUserId(1L); SysRole role = new SysRole(); role.setRoleId(1L);
        for (Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.US)) {
            LocaleContextHolder.setLocale(locale);
            assertEquals(MessageUtils.message("r07.user.admin.protected"), assertThrows(ServiceException.class, () -> new SysUserServiceImpl().checkUserAllowed(user)).getMessage());
            assertEquals(MessageUtils.message("r07.role.admin.protected"), assertThrows(ServiceException.class, () -> new SysRoleServiceImpl().checkRoleAllowed(role)).getMessage());
        }
    }

    @Test public void prohibitedJobsStillRejectBeforeAnySchedulerOrMapperCall() throws Exception {
        var controller = new SysJobController(); var service = mock(ISysJobService.class);
        var field = SysJobController.class.getDeclaredField("jobService"); field.setAccessible(true); field.set(controller, service);
        for (Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.US)) {
            LocaleContextHolder.setLocale(locale);
            for (String target : List.of("rmi://blocked", "ldap://blocked", "https://blocked", "java.lang.Runtime.exec()", "org.example.BlockedTask.run()")) {
                SysJob job = new SysJob(); job.setJobName("元数据原文"); job.setCronExpression("0 0 12 * * ?"); job.setInvokeTarget(target);
                for (var result : List.of(controller.add(job), controller.edit(job))) { assertEquals(500, result.get("code")); assertTrue(result.get("msg").toString().contains("元数据原文")); }
            }
            SysJob invalid = new SysJob(); invalid.setJobName("Cron fixture"); invalid.setCronExpression("invalid"); invalid.setInvokeTarget("task.run()");
            assertEquals(MessageUtils.message("r07.job.create.cron", invalid.getJobName()), controller.add(invalid).get("msg"));
        }
        verifyNoInteractions(service);
    }

    @Test public void emptyUserImportStillFailsBeforePersistence() {
        for (Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.US)) {
            LocaleContextHolder.setLocale(locale);
            assertEquals(MessageUtils.message("r07.user.import.empty"), assertThrows(ServiceException.class, () -> new SysUserServiceImpl().importUser(List.of(), false, "controlled")).getMessage());
        }
    }

    @Test public void duplicateImportRetainsOriginalAccountAndDoesNotWrite() throws Exception {
        var service = new SysUserServiceImpl(); var mapper = mock(SysUserMapper.class); var field = SysUserServiceImpl.class.getDeclaredField("userMapper"); field.setAccessible(true); field.set(service, mapper);
        SysUser input = new SysUser(); input.setUserName("原始账号-7"); when(mapper.selectUserByUserName(input.getUserName())).thenReturn(input);
        for (Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.US)) {
            LocaleContextHolder.setLocale(locale);
            String error = assertThrows(ServiceException.class, () -> service.importUser(List.of(input), false, "controlled")).getMessage();
            assertTrue(error.contains(input.getUserName())); assertTrue(error.contains(MessageUtils.message("r07.user.import.exists", 1, input.getUserName())));
        }
        verify(mapper, never()).insertUser(any()); verify(mapper, never()).updateUser(any());
    }
}
