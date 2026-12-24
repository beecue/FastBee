package com.fastbee.security;

import com.fastbee.base.session.Session;
import com.fastbee.base.util.AttributeUtils;
import com.fastbee.common.core.redis.MqttMessageCounter;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.data.controller.dashBoard.DashBoardController;
import com.fastbee.iot.model.dashBoard.DashMqttMetrics;
import com.fastbee.mqtt.acl.MqttAccessControl;
import com.fastbee.mqtt.handler.MqttPublish;
import com.fastbee.mqtt.manager.ClientManager;
import com.fastbee.mqtt.manager.ResponseManager;
import com.fastbee.mqtt.manager.RetainMsgManager;
import com.fastbee.mqtt.service.IMessageStore;
import com.fastbee.mqtt.service.impl.MqttMessagePublishImpl;
import com.fastbee.mqttclient.PubMqttClient;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttPubAckMessage;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static com.fastbee.common.constant.FastBeeConstant.REDIS.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** 用可控时钟及进程内替身执行两处发布、接收处理和仪表盘读取，不连接 MQTT 或 Redis。 */
public class R19MqttDayTest {
    private final Clock clock = mock(Clock.class);
    private final RedisCache cache = mock(RedisCache.class);
    private final Map<String, AtomicInteger> values = new ConcurrentHashMap<>();
    private final Map<String, Long> hours = new ConcurrentHashMap<>();
    private final MqttMessagePublishImpl broker = new MqttMessagePublishImpl();
    private final PubMqttClient client = new PubMqttClient();
    private final MqttPublish receiver = spy(new MqttPublish());
    private final DashBoardController dashboard = new DashBoardController();
    private static final String TOPIC = "/test/telemetry";

    @Before public void setup() throws Exception {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-11T15:59:59Z"));
        when(cache.incr2(anyString(), anyLong())).thenAnswer(call -> {
            String key = call.getArgument(0);
            long ttl = call.getArgument(1);
            int previous = values.computeIfAbsent(key, ignored -> new AtomicInteger()).getAndIncrement();
            if (previous == 0 && ttl > 0) {
                hours.put(key, ttl);
            }
            return (long) previous;
        });
        when(cache.getCacheObject(anyString())).thenAnswer(call -> {
            AtomicInteger value = values.get((String) call.getArgument(0));
            return value == null ? null : value.get();
        });
        set(dashboard, "redisCache", cache);
        set(receiver, "redisCache", cache);
        MqttMessageCounter counter = new MqttMessageCounter(cache, clock);
        for (Object holder : List.of(dashboard, receiver, broker, client)) {
            set(holder, "mqttMessageCounter", counter);
        }
        set(broker, "mqttClient", mock(PubMqttClient.class));
        MqttAsyncClient transport = mock(MqttAsyncClient.class);
        when(transport.publish(anyString(), any(MqttMessage.class))).thenReturn(mock(IMqttDeliveryToken.class));
        set(client, "client", transport);
        MqttAccessControl access = mock(MqttAccessControl.class);
        when(access.canPublish(any(), eq(TOPIC), anyString())).thenReturn(true);
        set(receiver, "mqttAccessControl", access);
        doNothing().when(receiver).sendToMQ(any());
        doNothing().when(receiver).sendMessageToClients(any());
    }

    private static void set(Object object, String name, Object value) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private void receive() {
        Channel channel = mock(Channel.class);
        ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
        when(ctx.channel()).thenReturn(channel);
        Session session = mock(Session.class);
        when(session.getClientId()).thenReturn("test");
        MqttPublishMessage message = MqttMessageBuilders.publish().topicName(TOPIC)
                .qos(MqttQoS.AT_MOST_ONCE).payload(Unpooled.EMPTY_BUFFER).build();
        try (var attributes = mockStatic(AttributeUtils.class);
             var clients = mockStatic(ClientManager.class);
             var retain = mockStatic(RetainMsgManager.class)) {
            attributes.when(() -> AttributeUtils.getSession(channel)).thenReturn(session);
            attributes.when(() -> AttributeUtils.getClientId(channel)).thenReturn("test");
            receiver.handler(ctx, message);
        } finally {
            message.release();
        }
    }

    @Test public void qosOneAckKeepsMessageIdAndClearsReservedFlags() throws Exception {
        Channel channel = mock(Channel.class);
        ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
        when(ctx.channel()).thenReturn(channel);
        Session session = mock(Session.class);
        when(session.getClientId()).thenReturn("test");
        IMessageStore store = mock(IMessageStore.class);
        set(receiver, "messageStore", store);
        MqttPublishMessage message = MqttMessageBuilders.publish().topicName(TOPIC)
                .qos(MqttQoS.AT_LEAST_ONCE).messageId(17).payload(Unpooled.EMPTY_BUFFER).build();
        try (var attributes = mockStatic(AttributeUtils.class);
             var clients = mockStatic(ClientManager.class);
             var retain = mockStatic(RetainMsgManager.class);
             var replies = mockStatic(ResponseManager.class)) {
            attributes.when(() -> AttributeUtils.getSession(channel)).thenReturn(session);
            attributes.when(() -> AttributeUtils.getClientId(channel)).thenReturn("test");
            receiver.handler(ctx, message);
            var ack = ArgumentCaptor.forClass(MqttPubAckMessage.class);
            replies.verify(() -> ResponseManager.responseMessage(same(session), ack.capture(), eq(true)));
            verifyNoInteractions(store);
            assertEquals(17, ack.getValue().variableHeader().messageId());
            assertEquals(MqttQoS.AT_MOST_ONCE, ack.getValue().fixedHeader().qosLevel());
        } finally {
            message.release();
        }
    }

    private void publish() {
        broker.publish(TOPIC, new byte[]{1}, null);
        client.publish(0, false, TOPIC, "1");
    }

    private void verifyMetrics(int todaySend, int todayReceive, int send, int received) {
        var metrics = (DashMqttMetrics) dashboard.metrics().get("data");
        System.out.println("统计 " + metrics + "，首次过期小时 " + hours);
        assertEquals(send, metrics.getSend_total().intValue());
        assertEquals(received, metrics.getReceive_total().intValue());
        assertEquals(todaySend, metrics.getToday_send().intValue());
        assertEquals(todayReceive, metrics.getToday_received().intValue());
    }

    @Test public void midnightAndFirstMessage() {
        receive();
        publish();
        verifyMetrics(2, 1, 2, 1);
        when(clock.instant()).thenReturn(Instant.parse("2026-12-11T16:00:00Z"));
        verifyMetrics(0, 0, 2, 1);
        receive();
        verifyMetrics(0, 1, 2, 2);
        publish();
        verifyMetrics(2, 1, 4, 2);
        when(clock.instant()).thenReturn(Instant.parse("2026-12-12T16:00:00Z"));
        verifyMetrics(0, 0, 4, 2);
    }

    @Test public void bothSendersAndReceiverUseDatedKeys() {
        broker.publish(TOPIC, new byte[]{1}, null);
        verifyMetrics(1, 0, 1, 0);
        client.publish(0, false, TOPIC, "1");
        verifyMetrics(2, 0, 2, 0);
        receive();
        verifyMetrics(2, 1, 2, 1);
        assertEquals(Map.of(MESSAGE_SEND_TODAY + ":2026-12-11", 48L,
                            MESSAGE_RECEIVE_TODAY + ":2026-12-11", 48L), hours);
        assertFalse(values.containsKey(MESSAGE_SEND_TODAY));
        assertFalse(values.containsKey(MESSAGE_RECEIVE_TODAY));
    }

    @Test public void undatedCountersRemainUntouched() {
        values.put(MESSAGE_SEND_TODAY, new AtomicInteger(87));
        values.put(MESSAGE_RECEIVE_TODAY, new AtomicInteger(36));
        values.put(MESSAGE_SEND_TOTAL, new AtomicInteger(500));
        values.put(MESSAGE_RECEIVE_TOTAL, new AtomicInteger(420));
        verifyMetrics(0, 0, 500, 420);
        publish();
        receive();
        verifyMetrics(2, 1, 502, 421);
        assertEquals(87, values.get(MESSAGE_SEND_TODAY).get());
        assertEquals(36, values.get(MESSAGE_RECEIVE_TODAY).get());
    }

    @Test public void concurrentSendsStayOnOneDay() throws Exception {
        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> writes = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                writes.add(pool.submit(this::publish));
            }
            for (Future<?> write : writes) {
                write.get();
            }
        }
        verifyMetrics(32, 0, 32, 0);
        assertEquals(32, values.get(MESSAGE_SEND_TODAY + ":2026-12-11").get());
        assertEquals(1, hours.size());
    }
}
