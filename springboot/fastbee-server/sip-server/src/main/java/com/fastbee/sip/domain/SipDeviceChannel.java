package com.fastbee.sip.domain;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fastbee.common.annotation.Excel;
import com.fastbee.common.core.domain.BaseEntity;
import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;

import java.math.BigDecimal;
import java.util.Date;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 监控设备通道信息对象 sip_device_channel
 *
 * @author zhuangpeng.li
 * @date 2023-02-23
 */
@Schema(name = "SipDeviceChannel", description = "监控设备通道信息对象 sip_device_channel")
@Data
public class SipDeviceChannel extends BaseEntity {
    private static final long serialVersionUID = 1L;

    /**
     * ID
     */
    @Schema(description = "ID")
    private Long id;

    /** 仅用于编辑已有设备时的生成前核验，不作为通道持久字段。 */
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private Long editDeviceId;

    /**
     * 租户ID
     */
    @Schema(description = "租户ID")
    @Excel(name = "租户ID")
    private Long tenantId;

    /**
     * 租户名称
     */
    @Schema(description = "租户名称")
    @Excel(name = "租户名称")
    private String tenantName;

    /**
     * 产品ID
     */
    @Schema(description = "产品ID")
    @Excel(name = "产品ID")
    private Long productId;

    /**
     * 产品名称
     */
    @Schema(description = "产品名称")
    @Excel(name = "产品名称")
    private String productName;

    /**
     * 产品ID
     */
    @Schema(description = "产品ID")
    @Excel(name = "产品ID")
    private Long userId;

    /**
     * 产品名称
     */
    @Schema(description = "产品名称")
    @Excel(name = "产品名称")
    private String userName;

    /**
     * 设备SipID
     */
    @Schema(description = "设备SipID")
    private String deviceSipId;

    /**
     * 通道SipID
     */
    @Schema(description = "通道SipID")
    @Excel(name = "通道SipID")
    private String channelSipId;

    /**
     * 通道名称
     */
    @Schema(description = "通道名称")
    @Excel(name = "通道名称")
    private String channelName;

    /**
     * 注册时间
     */
    @Schema(description = "注册时间")
    @JsonFormat(pattern = "yyyy-MM-dd")
    @Excel(name = "注册时间", width = 30, dateFormat = "yyyy-MM-dd")
    private Date registerTime;

    /**
     * 设备类型
     */
    @Schema(description = "设备类型")
    @Excel(name = "设备类型")
    private String deviceType;

    /**
     * 通道类型
     */
    @Schema(description = "通道类型")
    @Excel(name = "通道类型")
    private String channelType;

    /**
     * 城市编码
     */
    @Schema(description = "城市编码")
    @Excel(name = "城市编码")
    private String citycode;

    /**
     * 行政区域
     */
    @Schema(description = "行政区域")
    @Excel(name = "行政区域")
    private String civilcode;

    /**
     * 厂商名称
     */
    @Schema(description = "厂商名称")
    @Excel(name = "厂商名称")
    private String manufacture;

    /**
     * 产品型号
     */
    @Schema(description = "产品型号")
    @Excel(name = "产品型号")
    private String model;

    /**
     * 设备归属
     */
    @Schema(description = "设备归属")
    @Excel(name = "设备归属")
    private String owner;

    /**
     * 警区
     */
    @Schema(description = "警区")
    @Excel(name = "警区")
    private String block;

    /**
     * 安装地址
     */
    @Schema(description = "安装地址")
    @Excel(name = "安装地址")
    private String address;

    /** 父级id */
    @Schema(description = "父级id")
    @Excel(name = "父级id")
    private String parentid;

    /** 设备入网IP */
    @Schema(description = "设备入网IP")
    @Excel(name = "设备入网IP")
    private String ipaddress;

    /** 设备接入端口号 */
    @Schema(description = "设备接入端口号")
    @Excel(name = "设备接入端口号")
    private Integer port;

    /** 密码 */
    @Schema(description = "密码")
    @Excel(name = "密码")
    private String password;

    /** PTZ类型 */
    @Schema(description = "PTZ类型")
    @Excel(name = "PTZ类型")
    private Long ptztype;

    /** PTZ类型描述字符串 */
    @Schema(description = "PTZ类型描述字符串")
    @Excel(name = "PTZ类型描述字符串")
    private String ptztypetext;

    /**
     * 设备状态（1=-未使用，2-在线，3-离线，4-禁用）
     */
    @Schema(description = "设备状态（1=-未使用，2-在线，3-离线，4-禁用）")
    @Excel(name = "设备状态", readConverterExp = "1=-未使用，2-在线，3-离线，4-禁用")
    private Integer status;
    /**
     * 推流状态（1-未使用，2-录像中）
     */
    @Schema(description = "推流状态（1-未使用，2-录像中）")
    @Excel(name = "推流状态", readConverterExp = "1-未使用，2-录像中")
    private Integer streamPush;
    /**
     * 直播录像状态（1=-未使用，2-录像中）
     */
    @Schema(description = "直播录像状态（1-未使用，2-录像中）")
    @Excel(name = "直播录像状态", readConverterExp = "1-未使用，2-录像中")
    private Integer streamRecord;

    /**
     * 录像转存状态（1-未使用，2-录像中）
     */
    @Schema(description = "录像转存状态（1-未使用，2-录像中）")
    @Excel(name = "录像转存状态", readConverterExp = "1-未使用，2-录像中")
    private Integer videoRecord;

    /**
     * 设备经度
     */
    @Schema(description = "设备经度")
    @Excel(name = "设备经度")
    private BigDecimal longitude;

    /**
     * 设备纬度
     */
    @Schema(description = "设备纬度")
    @Excel(name = "设备纬度")
    private BigDecimal latitude;

    /**
     * 流媒体ID
     */
    @Schema(description = "流媒体ID")
    @Excel(name = "流媒体ID")
    private String streamid;

    /**
     * 子设备数
     */
    @Schema(description = "子设备数")
    @Excel(name = "子设备数")
    private Long subcount;

    /**
     * 是否有子设备（1-有, 0-没有）
     */
    @Schema(description = "是否有子设备（1-有, 0-没有）")
    @Excel(name = "是否有子设备", readConverterExp = "1=-有,,0=-没有")
    private Integer parental;

    /**
     * 是否含有音频（1-有, 0-没有）
     */
    @Schema(description = "是否含有音频（1-有, 0-没有）")
    @Excel(name = "是否含有音频", readConverterExp = "1=-有,,0=-没有")
    private Integer hasaudio;

    /**
     * 删除标志（0代表存在 2代表删除）
     */
    @Schema(description = "删除标志（0代表存在 2代表删除）")
    private String delFlag;
    

}