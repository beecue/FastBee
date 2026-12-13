package com.fastbee.iot.domain;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Builder;
import lombok.Data;
import lombok.AccessLevel;
import lombok.Setter;
import lombok.EqualsAndHashCode;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.fastbee.common.annotation.Excel;
import com.fastbee.common.utils.DateUtils;
import com.fastbee.common.core.domain.BaseEntity;

import java.util.Date;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 设备服务下发日志对象 iot_function_log
 * 
 * @author kerwincui
 * @date 2022-10-22
 */
@Schema(name = "FunctionLog", description = "设备服务下发日志对象 iot_function_log")
@Data
public class FunctionLog
{
    private static final long serialVersionUID = 1L;

    /** 仅接收查询条件，服务表没有可据此匹配的设备 ID。 */
    @JsonIgnore
    @Schema(hidden = true)
    private transient Long deviceId;

    /** 设备日志ID */
    @Schema(description = "设备日志ID")
    private Long id;

    /** 标识符 */
    @Schema(description = "标识符")
    @Excel(name = "标识符")
    private String identify;

    /** 仅用于查询时筛选条件 */
    private String prefixIdentify;

    @Schema(description = "物模型名称")
    private String modelName;


    /** 类型（1=服务下发，2=属性获取，3.OTA升级） */
    @Schema(description = "类型" + "；" + "（1=服务下发，2=属性获取，3.OTA升级）")
    @Excel(name = "类型", readConverterExp = "1==服务下发，2=属性获取，3.OTA升级")
    private Integer funType;

    /** 日志值 */
    @Schema(description = "日志值")
    @Excel(name = "日志值")
    private String funValue;
    /**
     * 显示值
     */
    @Schema(description = "显示值")
    private String showValue;

    /** 消息id */
    @Schema(description = "消息id")
    @Excel(name = "消息id")
    private String messageId;

    /** 设备名称 */
    @Schema(description = "设备名称")
    @Excel(name = "设备名称")
    private String deviceName;

    /** 设备编号 */
    @Schema(description = "设备编号")
    @Excel(name = "设备编号")
    private String serialNumber;

    /** 模式(1=影子模式，2=在线模式，3=其他) */
    @Schema(description = "模式" + "；" + "(1=影子模式，2=在线模式，3=其他)")
    @Excel(name = "模式(1=影子模式，2=在线模式，3=其他)")
    private Integer mode;

    /** 用户ID */
    @Schema(description = "用户ID")
    @Excel(name = "用户ID")
    private Long userId;

    /** 下发结果描述 */
    @Schema(description = "下发结果描述")
    @Excel(name = "下发结果描述")
    private String resultMsg;

    /** 下发结果代码 */
    @Schema(description = "下发结果代码")
    @Excel(name = "下发结果代码")
    private Integer resultCode;

    /**
     * 设备回复时间
     */
    @Schema(description = "设备回复时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date replyTime;

    /** 创建者 */
    @Schema(description = "创建者")
    private String createBy;

    /** 创建时间 */
    @Schema(description = "创建时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;
    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date beginTime;
    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date endTime;

    /** 仅由查询表单的纯日期结束值生成，显式时刻和内部调用沿用 endTime。 */
    @JsonIgnore
    @Schema(hidden = true)
    @Setter(AccessLevel.NONE)
    private transient Date endTimeExclusive;

    public void includeEndDay(Date day) {
        this.endTimeExclusive = DateUtils.addDays(day, 1);
    }

    private List<Long> list;
    /** 备注 */
    private String remark;

}
