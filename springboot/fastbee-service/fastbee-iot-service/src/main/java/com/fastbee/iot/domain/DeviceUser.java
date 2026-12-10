package com.fastbee.iot.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.fastbee.common.annotation.Excel;
import com.fastbee.common.core.domain.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 设备用户对象 iot_device_user
 * 
 * @author kerwincui
 * @date 2021-12-16
 */
@Schema(name = "DeviceUser", description = "设备用户对象 iot_device_user")
public class DeviceUser extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 固件ID */
    @Schema(description = "设备ID")
    private Long deviceId;

    /** 用户ID */
    @Schema(description = "用户ID")
    private Long userId;

    /** 设备名称 */
    @Schema(description = "设备名称")
    @Excel(name = "设备名称")
    private String deviceName;

    /** 用户昵称 */
    @Schema(description = "用户昵称")
    @Excel(name = "用户昵称")
    private String userName;

    /** 是否为设备所有者 */
    @Schema(description = "是否为设备所有者" + "；" + "0=否，1=是")
    @Excel(name = "是否为设备所有者")
    private Integer isOwner;

    /** 租户ID */
    @Schema(description = "租户ID")
    private Long tenantId;

    /** 租户名称 */
    @Schema(description = "租户名称")
    private String tenantName;

    /** 手机号码 */
    @Schema(description = "手机号码")
    private String phonenumber;

    /** 分享用户设备权限 */
    @Schema(description = "物模型权限")
    private String perms;

    /** 删除标志（0代表存在 2代表删除） */
    @Schema(description = "删除标志（0代表存在 2代表删除）")
    private String delFlag;

    public String getPerms() {
        return perms;
    }

    public void setPerms(String perms) {
        this.perms = perms;
    }

    public String getPhonenumber() {
        return phonenumber;
    }

    public void setPhonenumber(String phonenumber) {
        this.phonenumber = phonenumber;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public String getTenantName() {
        return tenantName;
    }

    public void setTenantName(String tenantName) {
        this.tenantName = tenantName;
    }

    public void setDeviceId(Long deviceId)
    {
        this.deviceId = deviceId;
    }

    public Long getDeviceId() 
    {
        return deviceId;
    }
    public void setUserId(Long userId) 
    {
        this.userId = userId;
    }

    public Long getUserId() 
    {
        return userId;
    }
    public void setDeviceName(String deviceName) 
    {
        this.deviceName = deviceName;
    }

    public String getDeviceName() 
    {
        return deviceName;
    }
    public void setUserName(String userName) 
    {
        this.userName = userName;
    }

    public String getUserName() 
    {
        return userName;
    }
    public void setIsOwner(Integer isOwner)
    {
        this.isOwner = isOwner;
    }

    public Integer getIsOwner()
    {
        return isOwner;
    }
    public void setDelFlag(String delFlag) 
    {
        this.delFlag = delFlag;
    }

    public String getDelFlag() 
    {
        return delFlag;
    }

    @Override
    public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
            .append("deviceId", getDeviceId())
            .append("userId", getUserId())
            .append("deviceName", getDeviceName())
            .append("userName", getUserName())
            .append("isOwner", getIsOwner())
            .append("delFlag", getDelFlag())
            .append("createBy", getCreateBy())
            .append("createTime", getCreateTime())
            .append("updateBy", getUpdateBy())
            .append("updateTime", getUpdateTime())
            .append("remark", getRemark())
            .toString();
    }
}
