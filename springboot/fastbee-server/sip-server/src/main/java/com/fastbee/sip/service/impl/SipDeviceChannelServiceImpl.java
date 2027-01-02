package com.fastbee.sip.service.impl;

import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.core.redis.RedisKeyBuilder;
import com.fastbee.common.utils.DateUtils;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.service.IDeviceService;
import com.baomidou.dynamic.datasource.annotation.DSTransactional;
import java.util.Date;
import com.fastbee.iot.mapper.DeviceUserMapper;
import com.fastbee.iot.domain.Product;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.iot.security.IotCredentialAccess;
import org.springframework.transaction.annotation.Transactional;
import java.util.Objects;
import java.util.HashSet;
import java.util.Locale;
import com.fastbee.sip.domain.SipDevice;
import com.fastbee.sip.domain.SipDeviceChannel;
import com.fastbee.sip.enums.DeviceChannelStatus;
import com.fastbee.sip.mapper.SipDeviceChannelMapper;
import com.fastbee.sip.mapper.SipDeviceMapper;
import com.fastbee.sip.model.BaseTree;
import com.fastbee.sip.model.VideoSessionInfo;
import com.fastbee.sip.server.VideoSessionManager;
import com.fastbee.sip.service.ISipDeviceChannelService;
import com.fastbee.sip.service.SipOfflineBatch.Attempt;
import com.fastbee.sip.service.SipOfflineBatch.Outcome;
import com.fastbee.sip.service.SipOfflineBatch.Reason;
import com.fastbee.sip.service.SipOfflineBatch.Skip;
import com.fastbee.sip.util.SipUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.fastbee.common.utils.SecurityUtils.getLoginUser;

/**
 * 监控设备通道信息Service业务层处理
 *
 * @author zhuangpeng.li
 * @date 2022-10-07
 */
@Service
public class SipDeviceChannelServiceImpl implements ISipDeviceChannelService {
    @Autowired
    private SipDeviceChannelMapper sipDeviceChannelMapper;

    @Autowired
    private DeviceMapper deviceMapper;

    @Autowired
    private IDeviceService deviceService;

    @Autowired
    private DeviceUserMapper deviceUserMapper;

    @Autowired
    private RedisCache redisCache;

    @Autowired
    private SipDeviceMapper sipDeviceMapper;

    @Autowired
    private VideoSessionManager streamSession;

    private static void require(boolean accepted) {
        if (!accepted) {
            throw new ServiceException(MessageUtils.message("operate.fail"));
        }
    }

    private static boolean positive(Long id) {
        return id != null && id > 0;
    }

    private static boolean matches(Long supplied, Long actual) {
        return supplied == null || supplied.equals(actual);
    }

    private static void bind(SipDeviceChannel item, SipDeviceChannel owner) {
        require(matches(item.getTenantId(), owner.getTenantId()) && matches(item.getProductId(), owner.getProductId())
                && matches(item.getUserId(), owner.getUserId()));
        item.setProductId(owner.getProductId());
        item.setProductName(owner.getProductName());
        item.setTenantId(owner.getTenantId());
        item.setTenantName(owner.getTenantName());
        item.setUserId(owner.getUserId());
        item.setUserName(owner.getUserName());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateChannel(String deviceId, SipDeviceChannel channel) {
        persistCatalog(deviceId, null, List.of(channel), false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateCatalog(String deviceId, Long registeredProduct, List<SipDeviceChannel> items) {
        persistCatalog(deviceId, registeredProduct, items, false);
    }

    private void persistCatalog(String deviceId, Long registeredProduct, List<SipDeviceChannel> items, boolean insertOnly) {
        require(deviceId != null && !deviceId.isBlank() && items != null && !items.isEmpty());
        List<SipDeviceChannel> owners = sipDeviceChannelMapper.lockChannelOwners(deviceId);
        require(owners.size() == 1);
        SipDeviceChannel owner = owners.get(0);
        require(deviceId.equals(owner.getDeviceSipId()) && positive(owner.getProductId())
                && positive(owner.getTenantId()) && positive(owner.getUserId()));
        require(registeredProduct == null || registeredProduct == 0L || registeredProduct.equals(owner.getProductId()));

        // 整个目录先判定归属和重复项，之后再写入。一个上报中失败即抛出，交由事务回退。
        HashSet<String> seen = new HashSet<>();
        for (SipDeviceChannel item : items) {
            require(item != null && deviceId.equals(item.getDeviceSipId()) && item.getId() == null);
            String channel = item.getChannelSipId();
            require(channel != null && !channel.isBlank() && channel.length() <= 64 && seen.add(channel));
            bind(item, owner);
            List<SipDeviceChannel> rows = sipDeviceChannelMapper.lockChannelPair(deviceId, channel);
            require(rows.size() <= 1 && (!insertOnly || rows.isEmpty()));
            if (!rows.isEmpty()) {
                SipDeviceChannel old = rows.get(0);
                require(positive(old.getId()) && deviceId.equals(old.getDeviceSipId())
                        && channel.equals(old.getChannelSipId()) && "0".equals(old.getDelFlag())
                        && owner.getProductId().equals(old.getProductId())
                        && owner.getTenantId().equals(old.getTenantId())
                        && owner.getUserId().equals(old.getUserId()));
                item.setId(old.getId());
            }
        }
        for (SipDeviceChannel item : items) {
            if (item.getId() == null) {
                insertOwned(item);
            } else {
                require(sipDeviceChannelMapper.updateCatalogItem(item) == 1);
            }
        }
    }

    private void insertOwned(SipDeviceChannel row) {
        row.setCreateTime(DateUtils.getNowDate());
        row.setDelFlag("0");
        require(sipDeviceChannelMapper.insertSipDeviceChannel(row) == 1);
    }

    /**
     * 查询监控设备通道信息
     *
     * @param channelId 监控设备通道信息主键
     * @return 监控设备通道信息
     */
    @Override
    public SipDeviceChannel selectSipDeviceChannelByChannelId(Long channelId) {
        return sipDeviceChannelMapper.selectSipDeviceChannelById(channelId);
    }

    @Override
    public SipDeviceChannel selectSipDeviceChannelByChannelSipId(String channelSipId) {
        return sipDeviceChannelMapper.selectSipDeviceChannelByChannelSipId(channelSipId);
    }

    @Override
    public List<SipDeviceChannel> selectSipDeviceChannelByDeviceSipId(String deviceSipId) {
        return sipDeviceChannelMapper.selectSipDeviceChannelByDeviceSipId(deviceSipId);
    }

    /**
     * 查询监控设备通道信息列表
     *
     * @param sipDeviceChannel 监控设备通道信息
     * @return 监控设备通道信息
     */
    @Override
    public List<SipDeviceChannel> selectSipDeviceChannelList(SipDeviceChannel sipDeviceChannel) {
        SysUser user = getLoginUser().getUser();
//        List<SysRole> roles=user.getRoles();
        // 租户
//        if(roles.stream().anyMatch(a->a.getRoleKey().equals("tenant"))){
//            sipDeviceChannel.setTenantId(user.getUserId());
//        }
        sipDeviceChannel.setTenantId(user.getUserId());
        List<SipDeviceChannel> list = sipDeviceChannelMapper.selectSipDeviceChannelList(sipDeviceChannel);
        List<SipDeviceChannel> newList = new ArrayList<>();
        if (list != null && list.size() > 0) {
            for (SipDeviceChannel channel : list) {
                newList.add(updateChannelStatus(channel));
            }
        }
        return newList;
    }

    public SipDeviceChannel updateChannelStatus(SipDeviceChannel channel) {
        String streamid = String.format("gb_play_%s_%s", channel.getDeviceSipId(), channel.getChannelSipId());
        VideoSessionInfo sinfo = streamSession.getSessionInfo(channel.getDeviceSipId(),
                channel.getChannelSipId(), streamid,"play");
        if (sinfo != null) {
            channel.setStreamPush(sinfo.isPushing() ? 1 : 0);
            channel.setStreamRecord(sinfo.isRecording() ? 1 : 0);
            channel.setVideoRecord(sinfo.isVideoRecord() ? 1 : 0);
        }
        return channel;
    }

    /**
     * 新增监控设备通道信息
     *
     * @param sipDeviceChannel 监控设备通道信息
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public String insertSipDeviceChannelGen(Long createNum, SipDeviceChannel input) {
        require(createNum != null && createNum >= 1 && createNum <= 10 && input != null && input.getId() == null);
        require(SecurityUtils.hasPermi("iot:video:add") && SecurityUtils.hasPermi("iot:device:add"));
        SysUser user = getLoginUser().getUser();
        require(user != null && positive(user.getUserId()) && positive(input.getProductId()));
        Long editing = input.getEditDeviceId();
        if (editing != null) {
            require(positive(editing) && SecurityUtils.hasPermi("iot:device:edit")
                    && SecurityUtils.hasPermi("iot:device:query"));
            Device existing = deviceMapper.lockDeviceForEdit(editing);
            // 新号会写入当前登录用户，故其必须是本设备实际所有者。原号已有通道时禁止另占新号。
            require(existing != null && editing.equals(existing.getDeviceId())
                    && Integer.valueOf(1).equals(existing.getStatus())
                    && user.getUserId().equals(existing.getUserId())
                    && existing.getSerialNumber() != null && !existing.getSerialNumber().isBlank()
                    && IotCredentialAccess.hasMatchingOwner(existing, deviceUserMapper.lockDeviceOwners(editing))
                    && deviceMapper.lockSipBindings(existing.getSerialNumber()).isEmpty());
        }
        Product product = sipDeviceChannelMapper.lockVideoProduct(input.getProductId());
        require(IotCredentialAccess.canUsePublishedVideo(user, product)
                && input.getProductId().equals(product.getProductId()));
        require(matches(input.getTenantId(), product.getTenantId()) && matches(input.getUserId(), user.getUserId()));
        String dev = input.getDeviceSipId();
        String channel = input.getChannelSipId();
        require(prefix(dev, input.getDeviceType()) && prefix(channel, input.getChannelType())
                && dev.substring(0, 6).equals(channel.substring(0, 6)));
        String dk = RedisKeyBuilder.buildSipDeviceidCacheKey(dev);
        String ck = RedisKeyBuilder.buildSipDeviceidCacheKey(channel);
        int base = counter(dk);
        int start = dk.equals(ck) ? base : counter(ck);
        require(base < 999999 && start + createNum <= 999999 && (!dk.equals(ck) || base + createNum + 1 <= 999999));
        String device = number(dev, base + 1);
        require(sipDeviceChannelMapper.lockExistingDevice(device).isEmpty()
                && sipDeviceChannelMapper.lockExistingSipDevice(device).isEmpty()
                && sipDeviceChannelMapper.lockGeneratedDevice(device).isEmpty());
        List<SipDeviceChannel> rows = new ArrayList<>();
        for (int i = 1; i <= createNum; i++) {
            String id = number(channel, start + i);
            require(sipDeviceChannelMapper.lockGeneratedChannel(id).isEmpty());
            SipDeviceChannel row = new SipDeviceChannel();
            row.setDeviceSipId(device);
            row.setChannelSipId(id);
            row.setDeviceType(input.getDeviceType());
            row.setChannelType(input.getChannelType());
            row.setCitycode(input.getCitycode());
            row.setStatus(DeviceChannelStatus.notused.getValue());
            row.setTenantId(product.getTenantId());
            row.setTenantName(product.getTenantName());
            row.setProductId(product.getProductId());
            row.setProductName(product.getProductName());
            row.setUserId(user.getUserId());
            row.setUserName(user.getUserName());
            rows.add(row);
        }
        rows.forEach(this::insertOwned);
        // 计数器不属于数据库事务。并发偏移或局部失败只允许留号，不回拨、不返回成功。
        if (dk.equals(ck)) {
            require(redisCache.incr(dk, createNum + 1) == base + createNum + 1);
        } else {
            require(redisCache.incr(dk, 1) == base + 1);
            require(redisCache.incr(ck, createNum) == start + createNum);
        }
        return device;
    }

    private int counter(String key) {
        Object value = redisCache.getCacheObject(key);
        if (value == null) {
            return 0;
        }
        require((value instanceof Integer || value instanceof Long || value instanceof String)
                && value.toString().matches("[0-9]{1,6}"));
        return Integer.parseInt(value.toString());
    }

    private static boolean prefix(String prefix, String type) {
        return prefix != null && type != null && prefix.matches("[0-9]{6}0000[0-9]{3}0")
                && type.equals(prefix.substring(10, 13));
    }

    private static String number(String prefix, int number) {
        return prefix + String.format(Locale.ROOT, "%06d", number);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertSipDeviceChannel(SipDeviceChannel item) {
        require(item != null);
        persistCatalog(item.getDeviceSipId(), null, List.of(item), true);
        return 1;
    }

    /**
     * 修改监控设备通道信息
     *
     * @param sipDeviceChannel 监控设备通道信息
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateSipDeviceChannel(SipDeviceChannel edit) {
        require(edit != null && validNumber(edit.getChannelSipId()));
        require(SecurityUtils.hasPermi("iot:video:edit"));
        // 表单仅提供定位线索。跨设备同号必须带原设备号，并与原行主键一致。
        String serial = edit.getDeviceSipId();
        String number = edit.getChannelSipId();
        require(validNumber(serial) && positive(edit.getId()));
        Device device = lockBoundDevice(serial);
        authorize(device);
        checkRegistration(device, false);
        SipDeviceChannel before = lockPair(device, number);
        require(edit.getId().equals(before.getId()) && matches(edit.getProductId(), before.getProductId())
                && matches(edit.getUserId(), before.getUserId()) && matches(edit.getTenantId(), before.getTenantId())
                && (edit.getDelFlag() == null || "0".equals(edit.getDelFlag())));
        require(hasEditableField(edit));
        require(sipDeviceChannelMapper.editChannel(before, edit) == 1);
        return 1;
    }

    private static boolean validNumber(String number) {
        return number != null && !number.isBlank() && number.length() <= 64 && number.equals(number.strip());
    }

    private static void authorize(Device device) {
        SysUser user = getLoginUser().getUser();
        require(user != null && positive(user.getUserId()) && IotCredentialAccess.canManageDevice(user, device));
    }

    private static void validate(Attempt attempt, Reason reason, boolean accepted) {
        if (attempt == null) {
            require(accepted);
        } else {
            attempt.expect(accepted, reason);
        }
    }

    private Device lockBoundDevice(String serial) {
        return lockBoundDevice(serial, null);
    }

    private Device lockBoundDevice(String serial, Attempt attempt) {
        List<Long> ids = sipDeviceChannelMapper.lockExistingDevice(serial);
        validate(attempt, Reason.DEVICE, ids.size() == 1 && positive(ids.get(0)));
        Device device = deviceMapper.lockSipRegistration(ids.get(0));
        validate(attempt, Reason.DEVICE, device != null && ids.get(0).equals(device.getDeviceId()) && serial.equals(device.getSerialNumber())
                && positive(device.getProductId()) && IotCredentialAccess.hasMatchingOwner(device,
                    deviceUserMapper.lockDeviceOwners(device.getDeviceId())));
        Product product = sipDeviceChannelMapper.lockVideoProduct(device.getProductId());
        validate(attempt, Reason.PRODUCT, product != null && device.getProductId().equals(product.getProductId())
                && device.getTenantId().equals(product.getTenantId()) && Integer.valueOf(3).equals(product.getDeviceType())
                && (product.getDelFlag() == null || "0".equals(product.getDelFlag())));
        return device;
    }

    private SipDevice checkRegistration(Device device, boolean required) {
        return checkRegistration(device, required, null);
    }

    private SipDevice checkRegistration(Device device, boolean required, Attempt attempt) {
        List<SipDevice> matches = sipDeviceChannelMapper.lockSipSource(device.getSerialNumber());
        // 普通编辑允许已建档但尚未注册的设备，不能把失效或冲突的注册当成缺省。
        if (!required && matches.isEmpty()) {
            return null;
        }
        validate(attempt, Reason.REGISTRATION, matches.size() == 1);
        SipDevice source = matches.get(0);
        validate(attempt, Reason.REGISTRATION, source != null && positive(source.getDeviceId())
                && device.getSerialNumber().equals(source.getDeviceSipId()) && "0".equals(source.getDelFlag())
                && (source.getProductId() == null || source.getProductId() == 0L
                    || device.getProductId().equals(source.getProductId())));
        return source;
    }

    private static void verifyChannel(Device device, String number, SipDeviceChannel row) {
        verifyChannel(device, number, row, null);
    }

    private static void verifyChannel(Device device, String number, SipDeviceChannel row, Attempt attempt) {
        validate(attempt, Reason.CHANNEL, row != null && positive(row.getId()) && number.equals(row.getChannelSipId())
                && device.getSerialNumber().equals(row.getDeviceSipId()) && "0".equals(row.getDelFlag())
                && device.getProductId().equals(row.getProductId()) && device.getTenantId().equals(row.getTenantId())
                && device.getUserId().equals(row.getUserId()));
    }

    private SipDeviceChannel lockPair(Device device, String number) {
        List<SipDeviceChannel> rows = sipDeviceChannelMapper.lockChannelPair(device.getSerialNumber(), number);
        require(rows.size() == 1);
        SipDeviceChannel row = rows.get(0);
        verifyChannel(device, number, row);
        return row;
    }

    private static boolean hasEditableField(SipDeviceChannel edit) {
        return (edit.getChannelName() != null && !edit.getChannelName().isEmpty())
                || edit.getDeviceType() != null
                || edit.getChannelType() != null
                || (edit.getCitycode() != null && !edit.getCitycode().isEmpty())
                || (edit.getCivilcode() != null && !edit.getCivilcode().isEmpty())
                || (edit.getManufacture() != null && !edit.getManufacture().isEmpty())
                || (edit.getModel() != null && !edit.getModel().isEmpty())
                || (edit.getOwner() != null && !edit.getOwner().isEmpty())
                || (edit.getBlock() != null && !edit.getBlock().isEmpty())
                || (edit.getAddress() != null && !edit.getAddress().isEmpty())
                || (edit.getParentid() != null && !edit.getParentid().isEmpty())
                || edit.getIpaddress() != null
                || edit.getPort() != null
                || (edit.getPassword() != null && !edit.getPassword().isEmpty())
                || edit.getPtztype() != null
                || (edit.getPtztypetext() != null && !edit.getPtztypetext().isEmpty())
                || edit.getLongitude() != null
                || edit.getLatitude() != null
                || edit.getSubcount() != null
                || edit.getParental() != null
                || edit.getHasaudio() != null
                || edit.getRemark() != null;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateSipDeviceChannelStatus(String number, Integer status) {
        require(validNumber(number) && status != null && status >= 1 && status <= 4);
        require(SecurityUtils.hasPermi("iot:video:edit"));
        List<SipDeviceChannel> hits = sipDeviceChannelMapper.findChannelNumber(number);
        if (hits.size() != 1) {
            return 0;
        }
        SipDeviceChannel observed = hits.get(0);
        require(observed != null && validNumber(observed.getDeviceSipId()));
        Device device = lockBoundDevice(observed.getDeviceSipId());
        authorize(device);
        checkRegistration(device, true);
        // 旧签名没有设备号。锁定时再次核全部同号行，不能按当前用户筛掉冲突行。
        List<SipDeviceChannel> current = sipDeviceChannelMapper.lockChannelNumber(number);
        if (current.size() != 1 || !sameChannel(observed, current.get(0))) {
            return 0;
        }
        SipDeviceChannel before = lockPair(device, number);
        require(sameChannel(observed, before));
        return writeStatus(before, status);
    }

    private static boolean sameChannel(SipDeviceChannel left, SipDeviceChannel right) {
        return right != null && Objects.equals(left.getId(), right.getId())
                && Objects.equals(left.getDeviceSipId(), right.getDeviceSipId())
                && Objects.equals(left.getChannelSipId(), right.getChannelSipId())
                && Objects.equals(left.getProductId(), right.getProductId())
                && Objects.equals(left.getTenantId(), right.getTenantId())
                && Objects.equals(left.getUserId(), right.getUserId())
                && Objects.equals(left.getDelFlag(), right.getDelFlag())
                && Objects.equals(left.getStatus(), right.getStatus())
                && Objects.equals(left.getRegisterTime(), right.getRegisterTime());
    }

    private int writeStatus(SipDeviceChannel row, Integer status) {
        require(row.getStatus() != null && row.getStatus() >= 1 && row.getStatus() <= 4);
        Date first = DeviceChannelStatus.online.getValue().equals(status) && row.getRegisterTime() == null
                ? DateUtils.getNowDate() : null;
        if (first == null && status.equals(row.getStatus())) {
            return 0;
        }
        require(sipDeviceChannelMapper.changeChannelStatus(row, status, first) == 1);
        return 1;
    }

    @Override
    @DSTransactional(rollbackFor = Exception.class)
    public Outcome unregister(SipDevice endpoint, Long productId) {
        Attempt attempt = Attempt.beginUnregister();
        attempt.expect(endpoint != null && validNumber(endpoint.getDeviceSipId()) && positive(productId)
                && endpoint.getIp() != null && !endpoint.getIp().isBlank()
                && endpoint.getPort() != null && endpoint.getPort() > 0, Reason.REGISTRATION);
        String serial = endpoint.getDeviceSipId();
        Device device = lockBoundDevice(serial, attempt);
        attempt.expect(productId.equals(device.getProductId()), Reason.PRODUCT);
        SipDevice source = checkRegistration(device, true, attempt);
        if (!endpoint.getIp().equals(source.getIp()) || !endpoint.getPort().equals(source.getPort())) {
            return Outcome.skipped(Skip.REFRESHED);
        }
        attempt.expect(device.getStatus() != null && device.getStatus() >= 1 && device.getStatus() <= 4, Reason.DEVICE);
        if (device.getStatus() <= 2) {
            return Outcome.skipped(Skip.INACTIVE);
        }
        return markOffline(device, sipDeviceChannelMapper.lockOfflineChannels(serial), null, attempt);
    }

    @Override
    @DSTransactional(rollbackFor = Exception.class)
    public Outcome markExpiredChannels(SipDevice observed, int timeout, Attempt attempt) {
        attempt.begin();
        attempt.expect(timeout > 0 && observed != null && validNumber(observed.getDeviceSipId())
                && positive(observed.getDeviceId()) && observed.getLastConnectTime() != null, Reason.SCAN);
        if ("2".equals(observed.getDelFlag())) {
            return Outcome.skipped(Skip.DELETED);
        }
        attempt.expect("0".equals(observed.getDelFlag()), Reason.SCAN);
        String serial = observed.getDeviceSipId();
        Device device = lockBoundDevice(serial, attempt);
        SipDevice source = checkRegistration(device, true, attempt);
        attempt.expect(observed.getDeviceId().equals(source.getDeviceId())
                && Objects.equals(observed.getProductId(), source.getProductId())
                && source.getLastConnectTime() != null, Reason.REGISTRATION);
        if (!Objects.equals(observed.getLastConnectTime(), source.getLastConnectTime())
                || !Objects.equals(observed.getRegisterTime(), source.getRegisterTime())) {
            return Outcome.skipped(Skip.REFRESHED);
        }
        attempt.expect(device.getStatus() != null && device.getStatus() >= 1 && device.getStatus() <= 4,
                Reason.DEVICE);
        if (device.getStatus() <= 2) {
            return Outcome.skipped(Skip.INACTIVE);
        }

        List<SipDeviceChannel> locked = sipDeviceChannelMapper.lockOfflineChannels(serial);
        Date now = sipDeviceChannelMapper.databaseTime(source.getDeviceId(), serial);
        if (now == null) {
            throw new IllegalStateException("SIP 缺少数据库时间");
        }
        long cutoff = now.getTime() - timeout * 1000L;
        if (source.getLastConnectTime().getTime() >= cutoff
                || (source.getRegisterTime() != null && source.getRegisterTime().getTime() >= cutoff)) {
            return Outcome.skipped(Skip.CURRENT);
        }

        return markOffline(device, locked, cutoff, attempt);
    }

    // 主动注销已经校验注册代次与端点，无需等待心跳过期。
    private Outcome markOffline(Device device, List<SipDeviceChannel> locked, Long cutoff, Attempt attempt) {
        String serial = device.getSerialNumber();
        // 先核完全部现行绑定。删除行不写入，仍参与现行编号的库内冲突检查。
        List<SipDeviceChannel> changes = new ArrayList<>();
        HashSet<String> numbers = new HashSet<>();
        boolean refreshed = false;
        for (SipDeviceChannel row : locked) {
            attempt.expect(row != null && serial.equals(row.getDeviceSipId()), Reason.CHANNEL);
            if ("2".equals(row.getDelFlag())) {
                continue;
            }
            String number = row.getChannelSipId();
            attempt.expect(validNumber(number) && numbers.add(number), Reason.CHANNEL);
            verifyChannel(device, number, row, attempt);
            attempt.expect(row.getStatus() != null && row.getStatus() >= 1 && row.getStatus() <= 4, Reason.CHANNEL);
            if (DeviceChannelStatus.online.getValue().equals(row.getStatus())) {
                refreshed |= cutoff != null && row.getRegisterTime() != null && row.getRegisterTime().getTime() >= cutoff;
                changes.add(row);
            }
        }
        if (!numbers.isEmpty()) {
            attempt.expect(locked.size() == sipDeviceChannelMapper.countChannelNumbers(serial), Reason.CHANNEL);
        }
        if (refreshed) {
            return Outcome.skipped(Skip.CHANNEL_REFRESHED);
        }
        for (SipDeviceChannel row : changes) {
            attempt.checkInterrupt();
            attempt.expect(sipDeviceChannelMapper.changeChannelStatus(row,
                    DeviceChannelStatus.offline.getValue(), null) == 1, Reason.WRITE_COUNT);
        }
        // 没有现行通道也要处理已过期的在线设备。状态 4 仅补齐通道。
        boolean online = device.getStatus() == 3;
        if (online) {
            attempt.checkInterrupt();
            if (cutoff == null) {
                deviceService.unregisterSipDevice(device);
            } else {
                attempt.expect(deviceService.expireSipDevice(device) > 0, Reason.WRITE_COUNT);
            }
        }
        attempt.checkInterrupt();
        return !online && changes.isEmpty() ? Outcome.skipped(Skip.OFFLINE) : new Outcome(online, changes.size(), null);
    }

    /**
     * 批量删除监控设备通道信息
     *
     * @param channelIds 需要删除的监控设备通道信息主键
     * @return 结果
     */
    @Override
    public int deleteSipDeviceChannelByChannelIds(Long[] channelIds)
    {
        return sipDeviceChannelMapper.deleteSipDeviceChannelByIds(channelIds);
    }

    /**
     * 删除监控设备通道信息信息
     *
     * @param channelId 监控设备通道信息主键
     * @return 结果
     */
    @Override
    public int deleteSipDeviceChannelByChannelId(Long channelId)
    {
        return sipDeviceChannelMapper.deleteSipDeviceChannelById(channelId);
    }

    @Override
    public List<BaseTree<SipDeviceChannel>> queryVideoDeviceTree(String deviceId, String parentId, boolean onlyCatalog) {
        SipDevice device = sipDeviceMapper.selectSipDeviceBySipId(deviceId);
        if (device == null) {
            return null;
        }
        if (parentId == null || parentId.equals(deviceId)) {
            // 字根节点开始查询
            List<SipDeviceChannel> rootNodes = getRootNodes(deviceId,  true, !onlyCatalog);
            return transportChannelsToTree(rootNodes, "");
        }

        if (parentId.length()%2 != 0) {
            return null;
        }
        if (parentId.length() == 10 ) {
            if (onlyCatalog) {
                return null;
            }
            // parentId为行业编码， 其下不会再有行政区划
            List<SipDeviceChannel> channels = sipDeviceChannelMapper.selectChannelByCivilCode(deviceId, parentId);
            return transportChannelsToTree(channels, parentId);
        }
        // 查询其下的行政区划和摄像机
        List<SipDeviceChannel> channelsForCivilCode = sipDeviceChannelMapper.selectChannelWithCivilCodeAndLength(deviceId, parentId, parentId.length() + 2);
        if (!onlyCatalog) {
            List<SipDeviceChannel> channels = sipDeviceChannelMapper.selectChannelByCivilCode(deviceId, parentId);

            for(SipDeviceChannel channel : channels) {
                boolean flag = false;
                for(SipDeviceChannel deviceChannel : channelsForCivilCode) {
                    if(channel.getChannelSipId().equals(deviceChannel.getChannelSipId())) {
                        flag = true;
                    }
                }
                if(!flag) {
                    channelsForCivilCode.add(channel);
                }
            }
        }
        return transportChannelsToTree(channelsForCivilCode, parentId);
    }

    private List<SipDeviceChannel> getRootNodes(String deviceId,  boolean haveCatalog, boolean haveChannel) {
        if (!haveCatalog && !haveChannel) {
            return null;
        }
        List<SipDeviceChannel> result = new ArrayList<>();
        // 使用行政区划
        Integer length = sipDeviceChannelMapper.getChannelMinLength(deviceId);
        if (length == null) {
            return null;
        }
        if (length <= 10) {
            if (haveCatalog) {
                List<SipDeviceChannel> provinceNode = sipDeviceChannelMapper.selectChannelWithCivilCodeAndLength(deviceId, null, length);
                if (provinceNode != null && provinceNode.size() > 0) {
                    result.addAll(provinceNode);
                }
            }
            if (haveChannel) {
                // 查询那些civilCode不在通道中的不规范通道，放置在根目录
                List<SipDeviceChannel> nonstandardNode = sipDeviceChannelMapper.selectChannelWithoutCiviCode(deviceId);
                if (nonstandardNode != null && nonstandardNode.size() > 0) {
                    result.addAll(nonstandardNode);
                }
            }
        }else {
            if (haveChannel) {
                List<SipDeviceChannel> deviceChannels = sipDeviceChannelMapper.selectSipDeviceChannelByDeviceSipId(deviceId);
                if (deviceChannels != null && deviceChannels.size() > 0) {
                    result.addAll(deviceChannels);
                }
            }
        }
        return result;
    }

    private List<BaseTree<SipDeviceChannel>> transportChannelsToTree(List<SipDeviceChannel> channels, String parentId) {
        if (channels == null) {
            return null;
        }
        List<BaseTree<SipDeviceChannel>> treeNotes = new ArrayList<>();
        if (channels.size() == 0) {
            return treeNotes;
        }
        for (SipDeviceChannel channel : channels) {
            BaseTree<SipDeviceChannel> node = new BaseTree<>();
            node.setId(channel.getChannelSipId());
            node.setDeviceId(channel.getDeviceSipId());
            node.setName(channel.getChannelName());
            node.setPid(parentId);
            node.setBasicData(channel);
            node.setParent(false);
            if (channel.getChannelSipId().length() > 8) {
                if (channel.getChannelSipId().length() > 13) {
                    String gbCodeType = channel.getChannelSipId().substring(10, 13);
                    node.setParent(gbCodeType.equals(SipUtil.BUSINESS_GROUP) || gbCodeType.equals(SipUtil.VIRTUAL_ORGANIZATION) );
                }
            } else {
                node.setParent(true);
            }
            treeNotes.add(node);
        }
        Collections.sort(treeNotes);
        return treeNotes;
    }
}
