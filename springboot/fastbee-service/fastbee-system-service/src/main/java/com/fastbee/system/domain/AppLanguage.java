package com.fastbee.system.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fastbee.common.core.domain.PageEntity;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;
import java.util.Date;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * app语言对象 app_language
 */
@EqualsAndHashCode(callSuper = true)
@Schema(name = "AppLanguage", description = "app语言 app_language")
@Data
@TableName("app_language" )
public class AppLanguage extends PageEntity implements Serializable {
    private static final long serialVersionUID=1L;

    /** 主键ID */
    @TableId(value = "id", type = IdType.AUTO)
    @Schema(description = "主键ID")
    private Long id;

    /** 语言 */
    @Schema(description = "语言")
    private String language;

    /** 国家 */
    @Schema(description = "国家")
    private String country;

    /** 时区 */
    @Schema(description = "时区")
    private String timeZone;

    /** 创建者 */
    @Schema(description = "创建者")
    private String createBy;

    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd")
    @Schema(description = "创建时间")
    private Date createTime;

    /** 语言名称 */
    @Schema(description = "语言名称")
    private String langName;

}
