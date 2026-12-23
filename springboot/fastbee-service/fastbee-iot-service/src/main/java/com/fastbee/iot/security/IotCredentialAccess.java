package com.fastbee.iot.security;

import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.Product;

import com.fastbee.iot.domain.DeviceUser;
import java.util.List;
import java.util.Objects;

public final class IotCredentialAccess {

    private IotCredentialAccess() {
    }

    public static boolean isPlatformManager(SysUser user) {
        return user.isAdmin() || (user.getRoles() != null && user.getRoles().stream()
                .anyMatch(role -> "manager".equals(role.getRoleKey())
                        && "1".equals(role.getDataScope()) && "0".equals(role.getStatus())));
    }

    /** A null scope is reserved for platform managers. */
    public static Long managedTenantId(SysUser user) {
        return isPlatformManager(user) ? null : Objects.requireNonNull(user.getUserId());
    }

    public static boolean canManageProduct(SysUser user, Product product) {
        return isPlatformManager(user) || Objects.requireNonNull(user.getUserId()).equals(product.getTenantId());
    }

    public static boolean canUseProduct(SysUser user, Product product) {
        return !"2".equals(product.getDelFlag()) && (canManageProduct(user, product)
                || (Integer.valueOf(1).equals(product.getIsSys()) && Integer.valueOf(2).equals(product.getStatus())));
    }

    /** 发布状态来自数据库产品，与设备未激活状态无关。删除标记遵循可选产品查询。 */
    public static boolean canUsePublishedVideo(SysUser user, Product product) {
        return user != null && user.getUserId() != null && user.getUserId() > 0
                && product != null && product.getProductId() != null && product.getProductId() > 0
                && product.getTenantId() != null && product.getTenantId() > 0
                && (product.getDelFlag() == null || "0".equals(product.getDelFlag()))
                && Integer.valueOf(2).equals(product.getStatus())
                && Integer.valueOf(3).equals(product.getDeviceType())
                && canUseProduct(user, product);
    }

    /** 校验设备和关系的原有归属。不能用操作者、分享行或候选产品替代原所有者。 */
    public static boolean hasMatchingOwner(Device device, List<DeviceUser> owners) {
        if (device == null || owners == null || owners.size() != 1 || owners.get(0) == null) {
            return false;
        }
        DeviceUser row = owners.get(0);
        return device.getDeviceId() != null && device.getDeviceId() > 0
                && device.getUserId() != null && device.getUserId() > 0
                && device.getTenantId() != null && device.getTenantId() > 0
                && device.getDeviceId().equals(row.getDeviceId())
                && device.getTenantId().equals(row.getTenantId())
                && device.getUserId().equals(row.getUserId())
                && Integer.valueOf(1).equals(row.getIsOwner())
                && (row.getDelFlag() == null || "0".equals(row.getDelFlag()));
    }

    public static boolean canManageDevice(SysUser user, Device device) {
        return isPlatformManager(user)
                || Objects.requireNonNull(user.getUserId()).equals(device.getUserId())
                || user.getUserId().equals(device.getTenantId());
    }
}
