package com.fastbee.system.domain.vo;

import com.fastbee.common.annotation.Excel;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.util.Date;
import io.swagger.v3.oas.annotations.media.Schema;


/**
 * app语言对象 app_language
 *
 * @author zhuangpeng.li
 * @date 2024-11-25
 */

@Schema(name = "AppLanguageVO", description = "app语言 app_language")
@Data
public class AppLanguageVO {

    /** 主键ID */
    @Excel(name = "主键ID")
    @Schema(description = "主键ID")
    private Long id;

    /** 语言 */
    @Excel(name = "语言")
    @Schema(description = "语言")
    private String language;

    /** 国家 */
    @Excel(name = "国家")
    @Schema(description = "国家")
    private String country;

    /** 时区 */
    @Excel(name = "时区")
    @Schema(description = "时区")
    private String timeZone;

    /** 创建者 */
    @Excel(name = "创建者")
    @Schema(description = "创建者")
    private String createBy;

    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @Schema(description = "创建时间")
    @Excel(name = "创建时间")
    private Date createTime;

    /** 语言名称 */
    @Excel(name = "语言名称")
    @Schema(description = "语言名称")
    private String langName;


}
