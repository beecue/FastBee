package com.fastbee.system.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fastbee.common.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 系统授权对象 sys_client
 *
 * @author zhuangpeng.li
 * @date 2024-12-12
 */
@EqualsAndHashCode(callSuper = true)
@Schema(name = "SysClient", description = "系统授权 sys_client")
@Data
@TableName("sys_client" )
public class SysClient extends BaseEntity {
    private static final long serialVersionUID=1L;

    /** id唯一标识 */
    @TableId(value = "id", type = IdType.AUTO)
    @Schema(description = "id唯一标识")
    private Long id;

    /** 客户端key */
    @Schema(description = "客户端key")
    private String clientKey;

    /** 客户端秘钥 */
    @Schema(description = "客户端秘钥")
    private String clientSecret;

    /** 客户端token */
    @Schema(description = "客户端token")
    private String token;

    /** 授权类型 */
    @Schema(description = "授权类型")
    private String grantType;

    /** 设备类型 */
    @Schema(description = "设备类型")
    private String deviceType;

    /** token固定超时 */
    @Schema(description = "token固定超时")
    private Long timeout;

    /** 是否生效（0-不生效，1-生效） */
    @Schema(description = "是否生效")
    private String enable;

    /** 删除标志（0代表存在 2代表删除） */
    @Schema(description = "删除标志")
    @TableLogic
    private String delFlag;

}
