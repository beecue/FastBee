package com.fastbee.sip.handler.req;

import com.fastbee.common.utils.DateUtils;
import com.google.common.util.concurrent.Striped;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.service.IDeviceService;
import com.fastbee.sip.conf.SysSipConfig;
import com.fastbee.sip.domain.SipConfig;
import com.fastbee.sip.domain.SipDevice;
import com.fastbee.sip.domain.SipDeviceChannel;
import com.fastbee.sip.handler.IReqHandler;
import com.fastbee.sip.model.SipDate;
import com.fastbee.sip.server.IGBListener;
import com.fastbee.sip.server.MessageInvoker;
import com.fastbee.sip.service.ISipConfigService;
import com.fastbee.sip.service.ISipDeviceChannelService;
import com.fastbee.sip.service.ISipDeviceService;
import com.fastbee.sip.service.SipOfflineBatch;
import com.fastbee.sip.util.DigestAuthUtil;
import gov.nist.javax.sip.address.AddressImpl;
import gov.nist.javax.sip.address.SipUri;
import gov.nist.javax.sip.header.Expires;
import gov.nist.javax.sip.header.SIPDateHeader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;

import javax.sip.InvalidArgumentException;
import javax.sip.RequestEvent;
import javax.sip.SipException;
import javax.sip.header.*;
import javax.sip.message.Request;
import javax.sip.message.Response;
import java.security.NoSuchAlgorithmException;
import java.text.ParseException;
import java.time.Duration;
import java.util.Calendar;
import java.util.concurrent.locks.Lock;
import java.util.List;
import java.util.Locale;

@Slf4j
@Component
public class RegisterReqHandler extends ReqAbstractHandler implements InitializingBean, IReqHandler {

    private final Striped<Lock> registrations = Striped.lazyWeakLock(1024);

    @Autowired
    private StringRedisTemplate registrationCache;

    @Autowired
    private ISipDeviceService sipDeviceService;
    @Autowired
    private ISipDeviceChannelService sipDeviceChannelService;
    @Autowired
    private IDeviceService deviceService;

    @Autowired
    private ISipConfigService sipConfigService;

    @Autowired
    private IGBListener sipListener;

    @Autowired
    private MessageInvoker messageInvoker;

    @Autowired
    private SysSipConfig sysSipConfig;

    @Override
    public void processMsg(RequestEvent evt) {
        try {
            log.info("收到注册请求，开始处理");
            Request request = evt.getRequest();
            Response response;
            FromHeader fromHeader = (FromHeader) request.getHeader(FromHeader.NAME);
            AddressImpl address = (AddressImpl) fromHeader.getAddress();
            SipUri uri = (SipUri) address.getURI();
            String sipId = uri.getUser();
            //取默认Sip配置
            SipConfig sipConfig = sipConfigService.selectSipConfigBydeviceSipId(sipId);
            if (sipConfig != null) {
                AuthorizationHeader authorhead = (AuthorizationHeader) request.getHeader(AuthorizationHeader.NAME);
                // 校验密码是否正确
                if (authorhead == null && !ObjectUtils.isEmpty(sipConfig.getPassword())) {
                    log.info("未携带授权头 回复401，sipId："+ sipId);
                    response = getMessageFactory().createResponse(Response.UNAUTHORIZED, request);
                    new DigestAuthUtil().generateChallenge(getHeaderFactory(), response, sipConfig.getDomain());
                    getServerTransaction(evt).sendResponse(response);
                    return;
                }

                boolean pcheck = new DigestAuthUtil().doAuthenticatePlainTextPassword(request,
                        sipConfig.getPassword());

                boolean syscheck = new DigestAuthUtil().doAuthenticatePlainTextPassword(request,
                        sysSipConfig.getPassword());
                if (!pcheck && !syscheck) {
                    // 注册失败
                    response = getMessageFactory().createResponse(Response.FORBIDDEN, request);
                    response.setReasonPhrase("wrong password");
                    log.info("[注册请求] 密码/SIP服务器ID错误, 回复403 sipId：" + sipId);
                    getServerTransaction(evt).sendResponse(response);
                    return;
                }
                response = getMessageFactory().createResponse(Response.OK, request);
                // 添加date头
                SIPDateHeader dateHeader = new SIPDateHeader();
                // 使用自己修改的
                SipDate sipDate = new SipDate(Calendar.getInstance(Locale.ENGLISH).getTimeInMillis());
                dateHeader.setDate(sipDate);
                response.addHeader(dateHeader);

                ExpiresHeader expiresHeader = (ExpiresHeader) request.getHeader(Expires.NAME);
                // 添加Contact头
                response.addHeader(request.getHeader(ContactHeader.NAME));
                // 添加Expires头
                response.addHeader(request.getExpires());
                ViaHeader viaHeader = (ViaHeader) request.getHeader(ViaHeader.NAME);
                String received = viaHeader.getReceived();
                int rPort = viaHeader.getRPort();
                // 本地模拟设备 received 为空 rPort 为 -1
                // 解析本地地址替代
                if (StringUtils.isEmpty(received) || rPort == -1) {
                    log.warn("本地地址替代! received:{},rPort:{} [{}:{}]", received, rPort, viaHeader.getHost(), viaHeader.getPort());
                    received = viaHeader.getHost();
                    rPort = viaHeader.getPort();
                }
                SipDevice device = new SipDevice();
                device.setStreamMode("UDP");
                device.setDeviceSipId(sipId);
                device.setIp(received);
                device.setPort(rPort);
                device.setHostAddress(received.concat(":").concat(String.valueOf(rPort)));
                if (expiresHeader != null && expiresHeader.getExpires() > 0) {
                    // 判断TCP还是UDP
                    boolean isTcp = false;
                    ViaHeader reqViaHeader = (ViaHeader) request.getHeader(ViaHeader.NAME);
                    String transport = reqViaHeader.getTransport();
                    if (transport.equals("TCP")) {
                        isTcp = true;
                    }
                    device.setTransport(isTcp ? "TCP" : "UDP");
                }
                CallIdHeader call = (CallIdHeader) request.getHeader(CallIdHeader.NAME);
                CSeqHeader sequence = (CSeqHeader) request.getHeader(CSeqHeader.NAME);
                Lock lock = registrations.get(sipId);
                lock.lock();
                try {
                    if (call == null || sequence == null || expiresHeader == null) {
                        response = getMessageFactory().createResponse(Response.BAD_REQUEST, request);
                    } else if (expiresHeader.getExpires() == 0) {
                        // 先提交注销，再回复。避免收到 200 后立即重注册时仍读到旧状态。
                        try {
                            unregister(device, sipConfig, call.getCallId(), sequence.getSeqNumber());
                        } catch (RuntimeException failure) {
                            log.warn("SIP 注销未确认，类型 {}", failure.getClass().getSimpleName());
                            response = getMessageFactory().createResponse(Response.SERVER_INTERNAL_ERROR, request);
                        }
                    }
                    getServerTransaction(evt).sendResponse(response);
                    if (response.getStatusCode() == Response.OK && expiresHeader.getExpires() > 0) {
                        finishRegistration(device, sipConfig, call.getCallId(), sequence.getSeqNumber(),
                                expiresHeader.getExpires());
                    }
                } finally {
                    lock.unlock();
                }

            }
        } catch (SipException | InvalidArgumentException | NoSuchAlgorithmException | ParseException e) {
            e.printStackTrace();
        }
    }

    /** 同一设备串行处理，旧代次或重复注销不改变当前注册。 */
    void unregister(SipDevice device, SipConfig config, String callId, long cseq) {
        String key = "sip:registration:" + device.getDeviceSipId();
        String last = registrationCache.opsForValue().get(key);
        int split = last == null ? -1 : last.indexOf(':');
        if (split <= 0 || !last.substring(split + 1).equals(callId)
                || cseq <= Long.parseLong(last.substring(0, split))) {
            return;
        }
        if (config != null && positiveId(config.getProductId())) {
            var outcome = sipDeviceChannelService.unregister(device, config.getProductId());
            if (outcome.skip() == null || outcome.skip() == SipOfflineBatch.Skip.OFFLINE) {
                registrationCache.opsForValue().set(key, cseq + ":" + callId, Duration.ofMinutes(1));
            }
        }
    }

    /** 注册已应答。后续持久化和目录处理各自有成功条件，失败不补发应答。 */
    private void finishRegistration(SipDevice device, SipConfig config, String callId, long cseq, int expires) {
        try {
            String serial = device.getDeviceSipId();
            if (serial == null || serial.isBlank() || callId == null || callId.isBlank() || cseq < 0 || expires < 0) {
                return;
            }
            String key = "sip:registration:" + serial;
            String last = registrationCache.opsForValue().get(key);
            int split = last == null ? -1 : last.indexOf(':');
            boolean current = split > 0 && callId.equals(last.substring(split + 1));
            if (current && cseq <= Long.parseLong(last.substring(0, split))) {
                return;
            }
            String stamp = cseq + ":" + callId;
            device.setRegisterTime(DateUtils.getNowDate());
            if (!sipDeviceService.updateDevice(device)) {
                return;
            }
            // 默认配置可能没有产品。不能用管理员、首条通道或默认产品补出缺失的归属。
            if (config == null || !positiveId(config.getProductId())) {
                return;
            }
            List<SipDeviceChannel> channels = sipDeviceChannelService.selectSipDeviceChannelByDeviceSipId(serial);
            if (channels == null || channels.isEmpty()) {
                return;
            }
            SipDeviceChannel binding = channels.get(0);
            java.util.Set<String> numbers = new java.util.HashSet<>();
            java.util.Set<Long> ids = new java.util.HashSet<>();
            for (SipDeviceChannel channel : channels) {
                if (channel == null || !positiveId(channel.getId()) || !ids.add(channel.getId())
                        || !"0".equals(channel.getDelFlag()) || !serial.equals(channel.getDeviceSipId())
                        || channel.getChannelSipId() == null || channel.getChannelSipId().isBlank()
                        || !numbers.add(channel.getChannelSipId()) || !config.getProductId().equals(channel.getProductId())
                        || !positiveId(channel.getUserId()) || !channel.getUserId().equals(binding.getUserId())
                        || !positiveId(channel.getTenantId()) || !channel.getTenantId().equals(binding.getTenantId())) {
                    return;
                }
            }
            Device stored = deviceService.selectDeviceBySerialNumber(serial);
            if (stored == null) {
                if (deviceService.insertDeviceAuto(serial, binding.getUserId(), config.getProductId()) != 1) {
                    return;
                }
                stored = deviceService.selectDeviceBySerialNumber(serial);
            }
            if (!matchesRegistration(stored, binding)) {
                return;
            }
            if (deviceService.confirmSipRegistration(stored, device.getIp())) {
                registrationCache.opsForValue().set(key, stamp, Duration.ofSeconds(expires));
                try {
                    onRegister(device);
                } finally {
                    // 在服务事务外补发；在线重报不会产生另一条上线事实。
                    try {
                        deviceService.dispatchPendingSipOnline(stored.getDeviceId());
                    } catch (RuntimeException e) {
                        log.warn("SIP 上线日志待检查，请核对已提交队列");
                    }
                }
            }
        } catch (RuntimeException failure) {
            log.warn("注册已应答，后处理异常，停止后续操作，类型 {}", failure.getClass().getSimpleName());
        }
    }

    private static boolean positiveId(Long value) {
        return value != null && value > 0;
    }

    private static boolean matchesRegistration(Device stored, SipDeviceChannel binding) {
        return stored != null && positiveId(stored.getDeviceId())
                && binding.getDeviceSipId().equals(stored.getSerialNumber())
                && binding.getProductId().equals(stored.getProductId())
                && binding.getTenantId().equals(stored.getTenantId())
                && binding.getUserId().equals(stored.getUserId());
    }

    public void onRegister(SipDevice device) {
        // TODO 查询设备信息和下挂设备信息 自动拉流
        messageInvoker.deviceInfoQuery(device);
        messageInvoker.catalogQuery(device);
        messageInvoker.subscribe(device,0,0,3600,"0",null,null);
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        String method = "REGISTER";
        sipListener.addRequestProcessor(method, this);
    }
}
