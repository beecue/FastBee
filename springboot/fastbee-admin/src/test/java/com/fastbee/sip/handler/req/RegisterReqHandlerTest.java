package com.fastbee.sip.handler.req;

import com.fastbee.sip.domain.SipConfig;
import com.fastbee.sip.domain.SipDevice;
import com.fastbee.sip.service.ISipDeviceChannelService;
import com.fastbee.sip.service.SipOfflineBatch;
import org.junit.Before;
import org.junit.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.time.Duration;

import static org.mockito.Mockito.*;

public class RegisterReqHandlerTest {
    private static final String SERIAL = "34020000001320000001";
    private static final String KEY = "sip:registration:" + SERIAL;
    private final RegisterReqHandler handler = new RegisterReqHandler();
    private final SipDevice endpoint = new SipDevice();
    private final SipConfig config = new SipConfig();
    private final ISipDeviceChannelService channels = mock(ISipDeviceChannelService.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);

    @Before
    public void setup() throws Exception {
        endpoint.setDeviceSipId(SERIAL);
        config.setProductId(42L);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        inject("registrationCache", redis);
        inject("sipDeviceChannelService", channels);
    }

    private void inject(String name, Object value) throws Exception {
        Field field = RegisterReqHandler.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(handler, value);
    }

    @Test
    public void currentRegistrationClosesOnceDespiteRetransmission() {
        when(values.get(KEY)).thenReturn("2:live:call", "4:live:call");
        when(channels.unregister(endpoint, 42L)).thenReturn(new SipOfflineBatch.Outcome(true, 1, null));
        handler.unregister(endpoint, config, "live:call", 4);
        handler.unregister(endpoint, config, "live:call", 4);
        verify(channels, times(1)).unregister(endpoint, 42L);
        verify(values).set(KEY, "4:live:call", Duration.ofMinutes(1));
    }

    @Test
    public void oldCallSequenceAndMissingRegistrationCannotCloseNewEndpoint() {
        when(values.get(KEY)).thenReturn("8:current", "8:current", "8:current", null);
        handler.unregister(endpoint, config, "old", 99);
        handler.unregister(endpoint, config, "current", 7);
        handler.unregister(endpoint, config, "current", 8);
        handler.unregister(endpoint, config, "current", 9);
        verify(channels, never()).unregister(any(), any());
    }

    @Test
    public void endpointMismatchLeavesCurrentStampUntouched() {
        when(values.get(KEY)).thenReturn("2:live");
        when(channels.unregister(endpoint, 42L))
                .thenReturn(SipOfflineBatch.Outcome.skipped(SipOfflineBatch.Skip.REFRESHED));
        handler.unregister(endpoint, config, "live", 4);
        verify(channels).unregister(endpoint, 42L);
        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
    }
}
