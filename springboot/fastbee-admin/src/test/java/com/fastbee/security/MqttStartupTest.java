package com.fastbee.security;

import com.alibaba.fastjson2.JSONObject;
import com.fastbee.common.core.mq.MQSendMessageBo;
import com.fastbee.common.core.redis.MqttMessageCounter;
import com.fastbee.common.core.thingsModel.ThingsModelValuesInput;
import com.fastbee.common.enums.ThingsModelType;
import com.fastbee.common.utils.gateway.mq.TopicsUtils;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.data.controller.DeviceController;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.ruleEngine.RuleProcess;
import com.fastbee.iot.service.IDeviceService;
import com.fastbee.iot.service.IEventLogService;
import com.fastbee.iot.service.IFunctionLogService;
import com.fastbee.iot.service.IProductService;
import com.fastbee.iot.service.IThingsModelService;
import com.fastbee.iot.tsdb.service.ILogService;
import com.fastbee.json.JsonProtocolService;
import com.fastbee.mq.model.ReportDataBo;
import com.fastbee.mq.service.IDataHandler;
import com.fastbee.mq.service.IMqttMessagePublish;
import com.fastbee.mqtt.manager.MqttRemoteManager;
import com.fastbee.mqtt.model.PushMessageBo;
import com.fastbee.mqtt.service.impl.DataHandlerImpl;
import com.fastbee.mqtt.service.impl.MqttMessagePublishImpl;
import com.fastbee.mqttclient.PubMqttClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** 保持 Spring Boot 默认的循环依赖限制，消息只到达测试替身。 */
public class MqttStartupTest {
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final IDeviceService devices = mock(IDeviceService.class);
    private final PubMqttClient client = mock(PubMqttClient.class);
    private final MqttRemoteManager remote = spy(new MqttRemoteManager());

    @Before
    public void start() {
        var factory = context.getDefaultListableBeanFactory();
        factory.setAllowCircularReferences(false);
        factory.registerSingleton("deviceService", devices);
        factory.registerSingleton("pubMqttClient", client);
        for (Class<?> type : List.of(IotDataAccessGuard.class, IProductService.class, IEventLogService.class,
                IFunctionLogService.class, IThingsModelService.class, ILogService.class,
                JsonProtocolService.class, RuleProcess.class, MqttMessageCounter.class)) {
            factory.registerSingleton(type.getName(), mock(type));
        }
        doNothing().when(remote).pushCommon(any());
        context.registerBean(MqttRemoteManager.class, () -> remote);
        context.register(DeviceController.class, MqttMessagePublishImpl.class, DataHandlerImpl.class, TopicsUtils.class);
        context.refresh();
        assertNotNull(context.getBean(DeviceController.class));
    }

    @After
    public void close() {
        context.close();
    }

    @Test
    public void deviceReportPublishesStatusOnceAfterSaving() {
        Device existing = new Device();
        existing.setIsShadow(1);
        when(devices.selectDeviceBySerialNumber("ABC")).thenReturn(existing);
        ReportDataBo report = new ReportDataBo();
        report.setSerialNumber("ABC");
        report.setProductId(12L);
        report.setMessage("{\"rssi\":-56}");

        context.getBean(IDataHandler.class).reportDevice(report);

        var order = inOrder(devices, client);
        order.verify(devices).reportDevice(any(Device.class), same(existing));
        order.verify(client).publish(1, false, "/12/ABC/status/post", "{\"status\":3,\"isShadow\":1,\"rssi\":-56}");
        verifyNoMoreInteractions(client);
    }

    @Test
    public void directStatusUsesSameTopicAndDeliveryOptions() {
        context.getBean(IMqttMessagePublish.class).publishStatus(23L, "D2", 4, 0, 20);
        verify(client).publish(1, false, "/23/D2/status/post", "{\"status\":4,\"isShadow\":0,\"rssi\":20}");
        verifyNoMoreInteractions(client);
    }

    @Test
    public void shadowCommandStillGoesToDataHandlerWithoutDevicePublish() {
        MQSendMessageBo command = new MQSendMessageBo();
        command.setProductId(12L);
        command.setSerialNumber("ABC");
        command.setProtocolCode("test");
        command.setType(ThingsModelType.PROP);
        command.setIsShadow(true);
        JSONObject value = new JSONObject();
        value.put("level", 10);
        command.setValue(value);

        context.getBean(IMqttMessagePublish.class).funcSend(command);

        var input = ArgumentCaptor.forClass(ThingsModelValuesInput.class);
        verify(devices).reportDeviceThingsModelValue(input.capture(), eq(ThingsModelType.PROP.getCode()), eq(true));
        assertEquals(Long.valueOf(12L), input.getValue().getProductId());
        assertEquals("ABC", input.getValue().getDeviceNumber());
        var item = input.getValue().getThingsModelValueRemarkItem().get(0);
        assertEquals("level", item.getId());
        assertEquals("10", item.getValue());
        verify(remote).pushCommon(argThat((PushMessageBo msg) -> "/12/ABC/ws/service".equals(msg.getTopic())));
        verifyNoInteractions(client);
    }
}
