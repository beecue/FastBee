package com.fastbee.sip.service.impl;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.google.common.util.concurrent.Striped;
import com.fastbee.sip.domain.MediaServer;
import com.fastbee.sip.domain.SipDevice;
import com.fastbee.sip.model.Stream;
import com.fastbee.sip.model.VideoSessionInfo;
import com.fastbee.sip.server.ISipCmd;
import com.fastbee.sip.server.VideoSessionManager;
import com.fastbee.sip.service.*;
import com.fastbee.sip.util.ZlmApiUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;

@Service
@Slf4j
public class PlayServiceImpl implements IPlayService {
    private static final long STREAM_START_TIMEOUT = TimeUnit.SECONDS.toMillis(15);
    private final Striped<Lock> streamLocks = Striped.lazyWeakLock(1024);

    @Autowired
    private ISipCmd sipCmd;

    @Autowired
    private IZmlHookService zmlHookService;

    @Autowired
    private VideoSessionManager streamSession;

    @Autowired
    private ISipDeviceService sipDeviceService;

    @Autowired
    private IMediaServerService mediaServerService;

    @Autowired
    private ZlmApiUtils zlmApiUtils;

    @Override
    public Stream play(String deviceId, String channelId, boolean record) {
        SipDevice dev = sipDeviceService.selectSipDeviceBySipId(deviceId);
        if (dev == null) {
            log.error("play dev is null,deviceId:{},channelId:{}", deviceId, channelId);
            return null;
        }
        String streamId = String.format(record ? "gb_playrecord_%s_%s" : "gb_play_%s_%s", deviceId, channelId);
        Lock lock = streamLocks.get(streamId);
        lock.lock();
        try {
            VideoSessionInfo session = streamSession.getSessionInfo(deviceId, channelId, streamId, null);
            if (session != null) {
                boolean active = record ? session.isRecording() : session.isPushing();
                long waiting = System.currentTimeMillis() - session.getPlayRequestedAt();
                MediaServer media = mediaServerService.selectMediaServerByServerId(session.getMediaServerId());
                if (media == null) {
                    return null;
                }
                // 在收到第一帧前 getRtpInfo 可能还看不到推流器。仅复用仍在监听的同一端口。
                if (!active && waiting >= 0 && waiting < STREAM_START_TIMEOUT && listening(media, session)) {
                    return zmlHookService.updateStream(session);
                }
                JSONObject rtpInfo = zlmApiUtils.getRtpInfo(media, streamId);
                if (rtpInfo == null || !Integer.valueOf(0).equals(rtpInfo.getInteger("code"))) {
                    return null;
                }
                // 迟到的流注销回调可能清空 pushing，实际推流端口仍与当前会话一致。
                if (rtpInfo.getBooleanValue("exist") && session.getPort() > 0
                        && rtpInfo.getIntValue("local_port") == session.getPort()) {
                    return zmlHookService.updateStream(session);
                }
                sipCmd.streamByeCmd(dev, channelId, streamId, null);
            }
            return zmlHookService.updateStream(sipCmd.playStreamCmd(dev, channelId, record));
        } finally {
            lock.unlock();
        }
    }

    private boolean listening(MediaServer media, VideoSessionInfo session) {
        if (session.getPort() <= 0) {
            return false;
        }
        JSONObject result = zlmApiUtils.listRtpServer(media);
        if (result == null || !Integer.valueOf(0).equals(result.getInteger("code"))) {
            return false;
        }
        JSONArray listeners = result.getJSONArray("data");
        for (int i = 0; listeners != null && i < listeners.size(); i++) {
            JSONObject listener = listeners.getJSONObject(i);
            if (session.getStream().equals(listener.getString("stream_id"))
                    && session.getPort() == listener.getIntValue("port")) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String closeStream(String deviceId, String channelId, String streamId) {
        if (!Objects.equals(String.format("gb_play_%s_%s", deviceId, channelId), streamId)) {
            throw new AccessDeniedException("视频流与设备通道不匹配");
        }
        Lock lock = streamLocks.get(streamId);
        lock.lock();
        try {
            return closeIfUnused(deviceId, channelId, streamId);
        } finally {
            lock.unlock();
        }
    }

    private String closeIfUnused(String deviceId, String channelId, String streamId) {
        VideoSessionInfo session = streamSession.getSessionInfo(deviceId, channelId, streamId, "play");
        if (session == null || !Objects.equals(deviceId, session.getDeviceId())
                || !Objects.equals(channelId, session.getChannelId()) || !Objects.equals(streamId, session.getStream())) {
            return "";
        }
        MediaServer mediaInfo = mediaServerService.selectMediaServerByServerId(session.getMediaServerId());
        if (mediaInfo == null) {
            return "";
        }
        JSONObject ret = zlmApiUtils.getMediaList(mediaInfo, "rtp", "rtmp", streamId);
        // A close request may arrive while another player is the only remaining reader.
        if (ret != null && Integer.valueOf(0).equals(ret.getInteger("code"))
                && Integer.valueOf(0).equals(ret.getInteger("totalReaderCount"))) {
            SipDevice dev = sipDeviceService.selectSipDeviceBySipId(deviceId);
            if (dev != null) {
                sipCmd.streamByeCmd(dev, channelId, streamId, null);
            }
        }
        return "";
    }
}
