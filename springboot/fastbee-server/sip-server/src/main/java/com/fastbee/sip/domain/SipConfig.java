package com.fastbee.sip.domain;

import com.fastbee.common.annotation.Excel;
import com.fastbee.common.core.domain.BaseEntity;
import lombok.Data;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * sip系统配置对象 sip_config
 *
 * @author zhuangpeng.li
 * @date 2023-02-21
 */
@Schema(name = "SipConfig", description = "sip系统配置对象 sip_config")
@Data
public class SipConfig extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 配置ID */
    @Schema(description = "配置ID")
    private Long id;

    /** 是否系统通用（0-否，1-是） */
    @Schema(description = "是否系统通用" + "；" + "（0-否，1-是）")
    @Excel(name = "是否系统通用", readConverterExp = "0=-否，1-是")
    private Integer isSys;

    /** 产品ID */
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
     * 使能开关
     */
    @Schema(description = "使能开关")
    @Excel(name = "使能开关")
    private Integer enabled;

    /**
     * 系统默认配置
     */
    @Schema(description = "系统默认配置")
    @Excel(name = "系统默认配置")
    private Integer isdefault;

    /**
     * 拓展sdp
     */
    @Schema(description = "拓展sdp")
    @Excel(name = "拓展sdp")
    private Integer seniorsdp;

    /**
     * 服务器域
     */
    @Schema(description = "服务器域")
    @Excel(name = "服务器域")
    private String domain;

    /**
     * 服务器sipid
     */
    @Schema(description = "服务器sipid")
    @Excel(name = "服务器sipid")
    private String serverSipid;

    /** sip认证密码 */
    @Schema(description = "sip认证密码")
    @Excel(name = "sip认证密码")
    private String password;

    /** sip接入IP */
    @Schema(description = "sip接入IP")
    @Excel(name = "sip接入IP")
    private String ip;

    /** sip接入端口号 */
    @Schema(description = "sip接入端口号")
    @Excel(name = "sip接入端口号")
    private Integer port;

    /** 删除标志（0代表存在 2代表删除） */
    @Schema(description = "删除标志")
    private String delFlag;
}
