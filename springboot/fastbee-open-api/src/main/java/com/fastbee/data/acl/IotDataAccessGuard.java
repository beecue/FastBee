package com.fastbee.data.acl;

import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.DeviceUser;
import com.fastbee.iot.domain.Product;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.DeviceUserMapper;
import com.fastbee.iot.mapper.ProductMapper;
import com.fastbee.iot.model.LogDeviceScope;
import com.fastbee.iot.model.EventLogScope;
import com.fastbee.iot.security.IotCredentialAccess;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.Objects;

/**
 * 按 ID 直取单条记录的接口必须复用列表接口的归属范围。
 * 列表查询在 Service 层按角色注入 tenantId/userId，而详情、凭据、修改、删除接口此前只校验权限字符串，
 * 配合自增主键可被遍历读取/操作他人数据。校验放在控制器边界：Service 方法同时被 MQTT broker
 * 线程和内部流程调用，那里没有登录态。
 */
@Component
public class IotDataAccessGuard {

    /* RuoYi 数据范围 1=全部数据权限，种子中 admin/manager/visitor 持有，保持其原有全局可见行为 */
    private static final String DATA_SCOPE_ALL = "1";

    @Resource
    private DeviceMapper deviceMapper;
    @Resource
    private DeviceUserMapper deviceUserMapper;
    @Resource
    private ProductMapper productMapper;

    public void assertDeviceAccessible(Long deviceId) {
        checkDevice(deviceMapper.selectDeviceByDeviceId(deviceId));
    }

    public void assertDeviceAccessibleBySerialNumber(String serialNumber) {
        checkDevice(deviceMapper.selectDeviceBySerialNumber(serialNumber));
    }

    public void assertProductAccessible(Long productId) {
        assertProductAccessible(productMapper.selectProductByProductId(productId));
    }

    public void assertProductAccessible(Product product) {
        if (product != null && !IotCredentialAccess.canManageProduct(currentUser(), product)) {
            throw new ServiceException("无权访问其他租户的产品");
        }
    }

    /**
     * 仅全局用户未指定设备 ID 时不限制范围，空集合表示无权查看。
     * 在开启日志分页前查范围，避免将设备查询误作日志第一页。
     */
    public LogDeviceScope visibleLogDevices(Long deviceId) {
        return visibleLogDevices(deviceId, logViewer());
    }

    public EventLogScope visibleEventDevices(Long deviceId) {
        SysUser user = logViewer();
        LogDeviceScope visible = visibleLogDevices(deviceId, user);
        return visible == null ? null : new EventLogScope(visible.deviceIds(), isGlobal(user) ? null : user.getUserId());
    }

    private LogDeviceScope visibleLogDevices(Long deviceId, SysUser user) {
        boolean global = isGlobal(user);
        if (global && deviceId == null) {
            return null;
        }
        return new LogDeviceScope(deviceMapper.selectVisibleLogDeviceIds(
                global ? null : user.getUserId(), deviceId));
    }

    /** 仅有编号的日志无法归到某台设备，即使是全局用户也不能按设备 ID 命中。 */
    public boolean canReadUnassignedLogs(Long deviceId) {
        return isGlobal(logViewer()) && deviceId == null;
    }

    private SysUser logViewer() {
        SysUser user = currentUser();
        if (user.getUserId() == null) {
            throw new ServiceException("登录状态已失效，请重新登录");
        }
        return user;
    }

    private void checkDevice(Device device) {
        if (device == null) {
            return;
        }
        SysUser user = currentUser();
        if (isGlobal(user)
                || Objects.equals(device.getUserId(), user.getUserId())
                || Objects.equals(device.getTenantId(), user.getUserId())
                || isShared(device.getDeviceId(), user.getUserId())) {
            return;
        }
        throw new ServiceException("无权访问其他用户的设备");
    }

    private boolean isShared(Long deviceId, Long userId) {
        DeviceUser share = deviceUserMapper.selectDeviceUserByDeviceIdAndUserId(deviceId, userId);
        return share != null && !"2".equals(share.getDelFlag());
    }

    private boolean isGlobal(SysUser user) {
        if (user.isAdmin()) {
            return true;
        }
        return user.getRoles() != null && user.getRoles().stream()
                .anyMatch(role -> DATA_SCOPE_ALL.equals(role.getDataScope()));
    }

    private SysUser currentUser() {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (loginUser == null || loginUser.getUser() == null) {
            throw new ServiceException("登录状态已失效，请重新登录");
        }
        return loginUser.getUser();
    }
}
