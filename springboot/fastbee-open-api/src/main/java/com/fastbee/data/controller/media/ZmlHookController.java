package com.fastbee.data.controller.media;

import com.alibaba.fastjson.JSONObject;
import com.fastbee.sip.service.IZmlHookService;
import com.fastbee.sip.service.MediaAccessTokens;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.function.Function;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "流媒体Hook")
@RestController
@RequestMapping("/zlmhook")
public class ZmlHookController
{

    @Autowired
    private IZmlHookService zmlHookService;

    @Autowired
    private MediaAccessTokens mediaAccessTokens;

    @Operation(summary = "访问流媒体服务器上的文件时触发回调")
    @ResponseBody
    @PostMapping(value = "/on_http_access", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onHttpAccess(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onHttpAccess);
    }
    @Operation(summary = "播放器鉴权事件回调")
    @ResponseBody
    @PostMapping(value = "/on_play", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onPlay(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onPlay);
    }
    @Operation(summary = "rtsp/rtmp/rtp推流鉴权事件回调")
    @ResponseBody
    @PostMapping(value = "/on_publish", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onPublish(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onPublish);
    }
    @Operation(summary = "流无人观看时事件回调")
    @ResponseBody
    @PostMapping(value = "/on_stream_none_reader", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onStreamNoneReader(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onStreamNoneReader);
    }
    @Operation(summary = "流未找到事件回调")
    @ResponseBody
    @PostMapping(value = "/on_stream_not_found", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onStreamNotFound(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onStreamNotFound);
    }
    @Operation(summary = "流注册或注销时触发此事件回调")
    @ResponseBody
    @PostMapping(value = "/on_stream_changed", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onStreamChanged(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onStreamChanged);
    }
    @Operation(summary = "流量统计事件回调")
    @ResponseBody
    @PostMapping(value = "/on_flow_report", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onFlowReport(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onFlowReport);
    }
    @Operation(summary = "rtp服务器长时间未收到数据超时回调")
    @ResponseBody
    @PostMapping(value = "/on_rtp_server_timeout", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onRtpServerTimeout(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onRtpServerTimeout);
    }

    @Operation(summary = "rtp发送停止回调")
    @ResponseBody
    @PostMapping(value = "/on_send_rtp_stopped", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onSendRtpStopped(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onSendRtpStopped);
    }

    @Operation(summary = "录制mp4完成后通知事件回调")
    @ResponseBody
    @PostMapping(value = "/on_record_mp4", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onRecordMp4(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onRecordMp4);
    }

    @Operation(summary = "流媒体服务器启动回调")
    @ResponseBody
    @PostMapping(value = "/on_server_started", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onServerStarted(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onServerStarted);
    }

    @Operation(summary = "流媒体服务器心跳回调")
    @ResponseBody
    @PostMapping(value = "/on_server_keepalive", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onServerKeepalive(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onServerKeepalive);
    }

    @Operation(summary = "流媒体服务器存活回调")
    @ResponseBody
    @PostMapping(value = "/on_server_exited", produces = "application/json;charset=UTF-8")
    public ResponseEntity<String> onServerExited(@RequestBody JSONObject json,
            @RequestParam(value = "hookToken", required = false) String token) {
        return handle(json, token, zmlHookService::onServerExited);
    }

    private ResponseEntity<String> handle(JSONObject body, String token, Function<JSONObject, JSONObject> handler) {
        if (body == null || !mediaAccessTokens.allowsHook(body.getString("mediaServerId"), token)) {
            JSONObject denied = new JSONObject();
            denied.put("code", 401);
            denied.put("msg", "Unauthorized media server");
            return new ResponseEntity<>(denied.toString(), HttpStatus.UNAUTHORIZED);
        }
        return new ResponseEntity<>(handler.apply(body).toString(), HttpStatus.OK);
    }
}
