package com.fastbee.iot.domain;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.fastbee.common.annotation.Excel;
import com.fastbee.common.core.domain.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 变量模板设备从机对象 iot_var_temp_salve
 *
 * @author kerwincui
 * @date 2022-12-12
 */
@Schema(name = "VarTempSalve", description = "变量模板设备从机对象 iot_var_temp_salve")
@EqualsAndHashCode(callSuper = true)
@Data
public class VarTempSalve extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键id */
    @Schema(description = "主键id")
    private Long id;

    /** 关联的模板id */
    @Schema(description = "关联的模板id")
    @Excel(name = "关联的模板id")
    private Long deviceTempId;

    /** 从机编号 */
    @Schema(description = "从机编号")
    @Excel(name = "从机编号")
    private Integer slaveAddr;

    /**
     * 功能编码
     */
    @Schema(description = "功能编码")
    private Integer code;

    /** $column.columnComment */
    @Excel(name = "${comment}", readConverterExp = "$column.readConverterExp()")
    private Integer slaveIndex;

    /** 从机ip地址 */
    @Schema(description = "从机ip地址")
    @Excel(name = "从机ip地址")
    private String slaveIp;

    /** 从机名称 */
    @Schema(description = "从机名称")
    @Excel(name = "从机名称")
    private String slaveName;

    /** 从机端口 */
    @Schema(description = "从机端口")
    @Excel(name = "从机端口")
    private Integer slavePort;

    /** 寄存器起始地址(10进制) */
    @Schema(description = "寄存器起始地址(10进制)")
    @Excel(name = "寄存器起始地址(10进制)")
    private Long addrStart;

    /** 寄存器结束地址(10进制) */
    @Schema(description = "寄存器结束地址(10进制)")
    @Excel(name = "寄存器结束地址(10进制)")
    private Long addrEnd;

    /** 寄存器批量读取个数*/
    @Schema(description = "寄存器批量读取个数")
    private Integer packetLength;

    /** 批量获取轮询时间(默认5分钟) */
    @Schema(description = "批量获取轮询时间(默认5分钟)")
    @Excel(name = "批量获取轮询时间(默认300s)")
    private Long timer;

    /** 状态 0-启动 1-失效 */
    @Schema(description = "状态 0-启动 1-失效")
    @Excel(name = "状态 0-启动 1-失效")
    private Integer status;


    /**
     * 轮询方式
     */
    private Integer pollingMethod;

}
