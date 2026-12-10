package com.fastbee.security;

import com.fastbee.common.utils.spring.SpringUtils;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.ResourceBundleMessageSource;
import java.lang.reflect.Field;
import java.util.concurrent.ScheduledExecutorService;
import static org.mockito.Mockito.mock;

/** 提供测试消息与不执行任务的审计调度替身，不启动执行器或连接任何系统。 */
final class TestMessages implements AutoCloseable {
    private final Field field;
    private final Object previous;
    TestMessages() throws Exception {
        field = SpringUtils.class.getDeclaredField("beanFactory"); field.setAccessible(true); previous = field.get(null);
        var factory = new DefaultListableBeanFactory();
        var messages = new ResourceBundleMessageSource(); messages.setBasename("i18n/messages");
        messages.setDefaultEncoding("UTF-8"); messages.setFallbackToSystemLocale(false);
        factory.registerSingleton("messageSource", messages);
        factory.registerSingleton("scheduledExecutorService", mock(ScheduledExecutorService.class));
        new SpringUtils().postProcessBeanFactory(factory);
    }
    @Override public void close() throws Exception { field.set(null, previous); }
}
