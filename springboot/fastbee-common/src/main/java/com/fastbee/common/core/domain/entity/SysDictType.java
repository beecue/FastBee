package com.fastbee.common.core.domain.entity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.fastbee.common.annotation.Excel;
import com.fastbee.common.annotation.Excel.ColumnType;
import com.fastbee.common.core.domain.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 字典类型表 sys_dict_type
 * 
 * @author ruoyi
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(name = "SysDictType", description = "字典类型表 sys_dict_type")
public class SysDictType extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 字典主键 */
    @Schema(description = "字典主键")
    @Excel(name = "字典主键", cellType = ColumnType.NUMERIC)
    private Long dictId;

    /** 字典名称 */
    @Schema(description = "字典名称")
    @Excel(name = "字典名称")
    private String dictName;

    /** 字典类型 */
    @Schema(description = "字典类型")
    @Excel(name = "字典类型")
    private String dictType;

    /** 状态（0正常 1停用） */
    @Schema(description = "状态（0正常 1停用）")
    @Excel(name = "状态", readConverterExp = "0=正常,1=停用")
    private String status;

    /** 字典类型标签 */
    @Schema(description = "中文字典标签")
    @TableField(exist = false)
    private String dictName_zh_CN;

    /** 字典类型标签 */
    @Schema(description = "英文字典标签")
    @TableField(exist = false)
    private String dictName_en_US;

    @TableField(exist = false)
    @Deprecated
    private String language;

}
