package com.fastbee.security;

import com.alibaba.fastjson.JSONObject;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.data.controller.media.MediaServerController;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.sip.conf.SysSipConfig;
import com.fastbee.sip.domain.MediaServer;
import com.fastbee.sip.mapper.MediaServerMapper;
import com.fastbee.sip.server.VideoSessionManager;
import com.fastbee.sip.service.MediaAccessTokens;
import com.fastbee.sip.service.impl.MediaServerServiceImpl;
import com.fastbee.sip.util.ZlmApiUtils;
import org.junit.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.*;

/** 禁止循环依赖，保留媒体配置解析并拦截对 ZLM 的请求。 */
public class MediaServerStartupTest {
    @Test
    public void mediaServerCheckStartsWithoutCircularReferences() {
        try (var context = new AnnotationConfigApplicationContext()) {
            var factory = context.getDefaultListableBeanFactory();
            factory.setAllowCircularReferences(false);
            for (Class<?> type : List.of(MediaServerMapper.class, DeviceMapper.class, VideoSessionManager.class,
                    MediaAccessTokens.class, SysSipConfig.class)) {
                factory.registerSingleton(type.getName(), mock(type));
            }
            var api = spy(new ZlmApiUtils());
            var response = JSONObject.parseObject("""
                    {"data":[{"general.mediaServerId":"test-node","rtmp.port":"1935",
                    "rtsp.port":"554","rtp_proxy.port":"10000"}]}
                    """);
            doReturn(response).when(api).sendPost(any(), any(), any());
            context.register(MediaServerController.class, MediaServerServiceImpl.class);
            context.registerBean(ZlmApiUtils.class, () -> api);
            context.refresh();

            var controller = context.getBean(MediaServerController.class);
            var result = controller.checkMediaServer("127.0.0.1", 8082L, "test");
            var node = (MediaServer) result.get(AjaxResult.DATA_TAG);
            verify(api).sendPost(same(node), eq("getServerConfig"), isNull());
            assertEquals("test-node", node.getServerId());
            assertEquals(Long.valueOf(1935), node.getPortRtmp());
            assertEquals(Long.valueOf(554), node.getPortRtsp());
            assertEquals(Long.valueOf(10000), node.getRtpProxyPort());
        }
    }
}
