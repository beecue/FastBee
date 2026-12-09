package com.fastbee.security;

import com.fastbee.common.constant.ScheduleConstants;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.spring.SpringUtils;
import com.fastbee.data.service.impl.DeviceJob;
import com.fastbee.data.service.impl.DeviceJobServiceImpl;
import com.fastbee.iot.mapper.DeviceJobMapper;
import com.fastbee.iot.service.IDeviceService;
import com.fastbee.mq.service.IMqttMessagePublish;
import com.fastbee.quartz.controller.SysJobController;
import com.fastbee.quartz.domain.SysJob;
import com.fastbee.quartz.mapper.SysJobMapper;
import com.fastbee.quartz.service.ISysJobLogService;
import com.fastbee.quartz.service.ISysJobService;
import com.fastbee.quartz.service.impl.SysJobServiceImpl;
import com.fastbee.quartz.task.RyTask;
import com.fastbee.quartz.util.JobInvokeUtil;
import com.fastbee.quartz.util.ScheduleUtils;
import com.fastbee.sip.mapper.SipDeviceMapper;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.Test;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.impl.StdSchedulerFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import javax.sql.DataSource;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class QuartzInvocationSecurityTest {
    private static final String RY_CLASS = "com.fastbee.quartz.task.RyTask";
    private static final String DEVICE_CLASS = "com.fastbee.data.service.impl.DeviceJob";
    private static final String OUTSIDE_CALL = "example.audit.ReadOnlyProbe.inspect('sample')";

    @Test
    public void acceptsExistingBeanAndClassFormsIncludingNoParentheses() {
        List<String> valid = Arrays.asList(
                "ryTask.ryNoParams", "ryTask.ryNoParams()",
                "ryTask.ryParams('ry')", "ryTask.ryParams(\"a,b (c)\")",
                "ryTask.ryMultipleParams('文本', true, 2000L, 12.5D, -2)",
                "deviceJob.syncDeviceStatus", "deviceJob.syncDeviceStatus()",
                "deviceJob.updateSipDeviceOnlineStatus(90)",
                RY_CLASS + ".ryNoParams()", DEVICE_CLASS + ".syncDeviceStatus()",
                DEVICE_CLASS + ".updateSipDeviceOnlineStatus(90)");
        for (String target : valid) {
            assertTrue(target, ScheduleUtils.whiteList(target));
        }
    }

    @Test
    public void rejectsMarkersInsideArgumentsSuffixesAndRelatedPackageNames() {
        List<String> invalid = Arrays.asList(
                OUTSIDE_CALL,
                OUTSIDE_CALL + "com.ruoyi.quartz.task",
                "example.audit.ReadOnlyProbe.inspect('com.ruoyi.quartz.task')",
                OUTSIDE_CALL + "com.fastbee.quartz.task.RyTask",
                "com.fastbee.quartz.task.RyTaskExtra.ryNoParams()",
                "com.fastbee.common.utils.file.FileUtils.deleteFile('security-test-placeholder')",
                "ryTask.getClass()", "ryTask.wait(1L)", "deviceJob.getClass()",
                "deviceJob.updateSipDeviceOnlineStatus('90')");
        for (String target : invalid) {
            assertFalse(target, ScheduleUtils.whiteList(target));
            assertThrows(ServiceException.class, () -> JobInvokeUtil.invokeMethod(job(1L, target)));
        }
    }

    @Test
    public void strictlyParsesArgumentsAndRejectsMalformedExpressions() {
        List<String> invalid = Arrays.asList(
                "", "ryTask.ryNoParams(", "ryTask.ryNoParams() trailing",
                "ryTask.ryParams('unterminated)", "ryTask.ryParams('value' + 'suffix')",
                "ryTask.ryParams('value',)", "ryTask.ryParams('one')('two')",
                "deviceJob.updateSipDeviceOnlineStatus(2147483648)",
                "ryTask.ryMultipleParams('a',true,1L,1e999D,1)");
        assertFalse(ScheduleUtils.whiteList(null));
        for (String target : invalid) {
            assertFalse(target, ScheduleUtils.whiteList(target));
        }
        List<Object[]> parameters = JobInvokeUtil.getMethodParams(
                "ryTask.ryMultipleParams('a,b (c)',false,-2L,1.25D,90)");
        assertArrayEquals(new Object[]{"a,b (c)", false, -2L, 1.25D, 90},
                JobInvokeUtil.getMethodParamsValue(parameters));
        assertArrayEquals(new Class<?>[]{String.class, Boolean.class, Long.class, Double.class, Integer.class},
                JobInvokeUtil.getMethodParamsType(parameters));
    }

    @Test
    public void executionUsesManagedBeansAndPreservesBuiltInDeviceJobs() throws Exception {
        try (Beans beans = new Beans()) {
            JobInvokeUtil.invokeMethod(job(1L, "ryTask.ryNoParams()"));
            JobInvokeUtil.invokeMethod(job(1L, RY_CLASS + ".ryParams('safe')"));
            JobInvokeUtil.invokeMethod(job(1L, "ryTask.ryMultipleParams('a,b', true, 1L, 2.5D, 3)"));
            assertEquals(3, beans.calls.get());

            JobInvokeUtil.invokeMethod(job(2L, "deviceJob.syncDeviceStatus"));
            JobInvokeUtil.invokeMethod(job(3L, DEVICE_CLASS + ".updateSipDeviceOnlineStatus(90)"));
            verify(beans.devices).selectDeviceActive();
            verify(beans.sipDevices).selectOfflineSipDevice(anyString());
        }
    }

    @Test
    public void beanNameCannotBeSubstitutedWithAnotherObject() throws Exception {
        try (Beans beans = new Beans()) {
            beans.factory.destroySingleton("ryTask");
            beans.factory.registerSingleton("ryTask", new Object());
            assertThrows(ServiceException.class, () -> JobInvokeUtil.invokeMethod(job(1L, "ryTask.ryNoParams()")));
        }
    }

    @Test
    public void invalidCreateEditRunAndResumeFailBeforeMutation() throws Exception {
        SysJobMapper mapper = mock(SysJobMapper.class);
        Scheduler scheduler = mock(Scheduler.class);
        SysJobServiceImpl service = service(mapper, scheduler);
        SysJob invalid = job(1L, OUTSIDE_CALL + "com.ruoyi.quartz.task");
        assertThrows(ServiceException.class, () -> service.insertJob(invalid));
        verifyNoInteractions(mapper, scheduler);

        SysJob stored = job(1L, "ryTask.ryNoParams()");
        when(mapper.selectJobById(1L)).thenReturn(stored);
        assertThrows(ServiceException.class, () -> service.updateJob(invalid));
        verify(mapper, never()).updateJob(any());
        verifyNoInteractions(scheduler);

        when(mapper.selectJobById(1L)).thenReturn(invalid);
        assertThrows(ServiceException.class, () -> service.run(stored));
        assertThrows(ServiceException.class, () -> service.resumeJob(stored));
        assertThrows(ServiceException.class, () -> service.updateSchedulerJob(invalid, "DEFAULT"));
        assertThrows(ServiceException.class, () -> ScheduleUtils.createScheduleJob(scheduler, invalid));
        verify(mapper, never()).updateJob(any());
        verifyNoInteractions(scheduler);
    }

    @Test
    public void controllerRejectsInvalidExpressionsBeforeSaving() throws Exception {
        ISysJobService service = mock(ISysJobService.class);
        SysJobController controller = new SysJobController();
        inject(controller, "jobService", service);
        SysJob invalid = job(1L, OUTSIDE_CALL + "com.ruoyi.quartz.task");
        assertEquals(500, controller.add(invalid).get("code"));
        assertEquals(500, controller.edit(invalid).get("code"));
        verifyNoInteractions(service);
    }

    @Test
    public void startupSkipsInvalidStoredJobsAndLoadsLaterValidJobs() throws Exception {
        SysJobMapper mapper = mock(SysJobMapper.class);
        Scheduler scheduler = mock(Scheduler.class);
        SysJob invalid = job(1L, OUTSIDE_CALL);
        SysJob valid = job(2L, "deviceJob.syncDeviceStatus");
        when(mapper.selectJobAll()).thenReturn(Arrays.asList(invalid, valid));
        DeviceJobMapper devices = mock(DeviceJobMapper.class);
        when(devices.selectJobAll()).thenReturn(Collections.emptyList());
        DeviceJobServiceImpl startup = new DeviceJobServiceImpl();
        inject(startup, "scheduler", scheduler);
        inject(startup, "jobMapper", devices);
        inject(startup, "sysJobMapper", mapper);
        startup.init();
        verify(scheduler).scheduleJob(argThat(detail -> detail.getKey().equals(
                ScheduleUtils.getJobKey(2L, "DEFAULT"))), any(Trigger.class));
        verify(scheduler, never()).checkExists(ScheduleUtils.getJobKey(1L, "DEFAULT"));
    }

    @Test
    public void legitimateLifecycleRetainsPauseRunResumeAndEditBehavior() throws Exception {
        try (Beans beans = new Beans()) {
            Scheduler scheduler = scheduler();
            try {
                SysJob stored = job(1L, "ryTask.ryNoParams()");
                SysJobMapper mapper = mock(SysJobMapper.class);
                when(mapper.insertJob(stored)).thenReturn(1);
                when(mapper.updateJob(any())).thenReturn(1);
                when(mapper.deleteJobById(1L)).thenReturn(1);
                when(mapper.selectJobById(1L)).thenAnswer(call -> stored);
                SysJobServiceImpl service = service(mapper, scheduler);
                assertEquals(1, service.insertJob(stored));
                JobKey key = ScheduleUtils.getJobKey(1L, "DEFAULT");
                assertTrue(scheduler.checkExists(key));
                assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(
                        ScheduleUtils.getTriggerKey(1L, "DEFAULT")));

                scheduler.start();
                SysJob request = job(1L, OUTSIDE_CALL);
                request.setJobGroup("caller-supplied-group");
                assertTrue(service.run(request));
                assertTrue("Immediate run did not finish", beans.ran.await(5, TimeUnit.SECONDS));
                assertEquals(1, beans.calls.get());
                assertEquals(1, service.resumeJob(request));
                Trigger.TriggerState resumed = scheduler.getTriggerState(ScheduleUtils.getTriggerKey(1L, "DEFAULT"));
                assertTrue(resumed == Trigger.TriggerState.NORMAL || resumed == Trigger.TriggerState.BLOCKED);
                assertEquals(1, service.pauseJob(stored));

                stored.setInvokeTarget("ryTask.ryParams('edited')");
                assertEquals(1, service.updateJob(stored));
                JobDetail scheduled = scheduler.getJobDetail(key);
                SysJob data = (SysJob) scheduled.getJobDataMap().get(ScheduleConstants.TASK_PROPERTIES);
                assertEquals("ryTask.ryParams('edited')", data.getInvokeTarget());
                assertFalse(service.run(job(99L, "ryTask.ryNoParams()")));
                service.deleteJob(stored);
                assertFalse(scheduler.checkExists(key));
            } finally {
                scheduler.shutdown(true);
            }
        }
    }

    @Test
    public void cronStillRunsWithAndWithoutConcurrentExecution() throws Exception {
        for (String concurrent : Arrays.asList("0", "1")) {
            try (Beans beans = new Beans()) {
                Scheduler scheduler = scheduler();
                try {
                    SysJob job = job(1L, "ryTask.ryNoParams()");
                    job.setConcurrent(concurrent);
                    job.setStatus("0");
                    job.setCronExpression("0/1 * * * * ?");
                    ScheduleUtils.createScheduleJob(scheduler, job);
                    scheduler.start();
                    assertTrue("Cron did not execute", beans.ran.await(5, TimeUnit.SECONDS));
                    scheduler.pauseAll();
                    assertTrue(beans.calls.get() >= 1);
                } finally {
                    scheduler.shutdown(true);
                }
            }
        }
    }

    @Test
    public void deviceTimersAndSceneTimersStillPublishTheirOriginalActions() throws Exception {
        try (Beans beans = new Beans()) {
            IMqttMessagePublish publisher = mock(IMqttMessagePublish.class);
            beans.factory.registerSingleton("mqttMessagePublish", publisher);
            com.fastbee.iot.domain.DeviceJob timer = new com.fastbee.iot.domain.DeviceJob();
            timer.setJobType(1);
            timer.setProductId(41L);
            timer.setSerialNumber("test-device");
            timer.setActions("[{\"id\":\"temperature\",\"value\":\"23\",\"type\":1},"
                    + "{\"id\":\"switch\",\"value\":\"1\",\"type\":2}]");
            com.fastbee.data.quartz.JobInvokeUtil.invokeMethod(timer);
            verify(publisher).publishProperty(eq(41L), eq("test-device"),
                    argThat(values -> values.size() == 1 && "23".equals(values.get(0).getValue())), eq(0));
            verify(publisher).publishFunction(eq(41L), eq("test-device"),
                    argThat(values -> values.size() == 1 && "switch".equals(values.get(0).getId())), eq(0));

            timer.setJobType(3);
            timer.setActions("[{\"id\":\"switch\",\"value\":\"0\",\"type\":2,"
                    + "\"productId\":42,\"serialNumber\":\"scene-device\"}]");
            com.fastbee.data.quartz.JobInvokeUtil.invokeMethod(timer);
            verify(publisher).publishFunction(eq(42L), eq("scene-device"),
                    argThat(values -> values.size() == 1 && "0".equals(values.get(0).getValue())), eq(0));
        }
    }

    private static Scheduler scheduler() throws Exception {
        Properties settings = new Properties();
        settings.setProperty("org.quartz.scheduler.instanceName", "quartz-security-" + UUID.randomUUID());
        settings.setProperty("org.quartz.threadPool.threadCount", "1");
        settings.setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore");
        return new StdSchedulerFactory(settings).getScheduler();
    }

    private static SysJob job(Long id, String target) {
        SysJob job = new SysJob();
        job.setJobId(id);
        job.setJobName("security-regression");
        job.setJobGroup("DEFAULT");
        job.setInvokeTarget(target);
        job.setCronExpression("0 0 0 1 1 ? 2099");
        job.setConcurrent("1");
        job.setStatus("1");
        job.setMisfirePolicy("3");
        return job;
    }

    private static SysJobServiceImpl service(SysJobMapper mapper, Scheduler scheduler) throws Exception {
        SysJobServiceImpl service = new SysJobServiceImpl();
        inject(service, "jobMapper", mapper);
        inject(service, "scheduler", scheduler);
        return service;
    }

    private static void inject(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static class Beans implements AutoCloseable {
        private final DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        private final AtomicInteger calls = new AtomicInteger();
        private final CountDownLatch ran = new CountDownLatch(1);
        private final IDeviceService devices = mock(IDeviceService.class);
        private final SipDeviceMapper sipDevices = mock(SipDeviceMapper.class);
        private final Field factoryField;
        private final Object previousFactory;

        private Beans() throws Exception {
            factoryField = SpringUtils.class.getDeclaredField("beanFactory");
            factoryField.setAccessible(true);
            previousFactory = factoryField.get(null);
            new SpringUtils().postProcessBeanFactory(factory);
            ProxyFactory proxy = new ProxyFactory(new RyTask());
            proxy.setProxyTargetClass(true);
            proxy.addAdvice((MethodInterceptor) invocation -> {
                Object value = invocation.proceed();
                calls.incrementAndGet();
                ran.countDown();
                return value;
            });
            factory.registerSingleton("ryTask", proxy.getProxy());
            DeviceJob deviceJob = new DeviceJob();
            inject(deviceJob, "deviceService", devices);
            inject(deviceJob, "sipDeviceMapper", sipDevices);
            when(devices.selectDeviceActive()).thenReturn(Collections.emptyList());
            when(sipDevices.selectOfflineSipDevice(anyString())).thenReturn(Collections.emptyList());
            factory.registerSingleton("deviceJob", deviceJob);
            factory.registerSingleton("sysJobLogService", mock(ISysJobLogService.class));
            DynamicRoutingDataSource routing = mock(DynamicRoutingDataSource.class);
            DataSource source = mock(DataSource.class);
            Connection connection = mock(Connection.class);
            DatabaseMetaData metadata = mock(DatabaseMetaData.class);
            when(routing.getDataSources()).thenReturn(Collections.singletonMap("master", source));
            when(source.getConnection()).thenReturn(connection);
            when(connection.getMetaData()).thenReturn(metadata);
            when(metadata.getDatabaseProductName()).thenReturn("MySQL");
            factory.registerSingleton("dataSource", routing);
        }

        @Override
        public void close() throws Exception {
            factoryField.set(null, previousFactory);
            factory.destroySingletons();
        }
    }
}
