package com.fastbee.system.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.fastbee.common.core.domain.BaseEntity;
import com.fastbee.common.xss.Xss;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 通知公告表 sys_notice
 * 
 * @author ruoyi
 */
@Schema(name = "SysNotice", description = "通知公告表 sys_notice")
public class SysNotice extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 公告ID */
    @Schema(description = "公告ID")
    private Long noticeId;

    /** 公告标题 */
    @Schema(description = "公告标题")
    private String noticeTitle;

    /** 公告类型（1通知 2公告） */
    @Schema(description = "公告类型（1通知 2公告）")
    private String noticeType;

    /** 公告内容 */
    @Schema(description = "公告内容")
    private String noticeContent;

    /** 公告状态（0正常 1关闭） */
    @Schema(description = "公告状态（0正常 1关闭）")
    private String status;

    public Long getNoticeId()
    {
        return noticeId;
    }

    public void setNoticeId(Long noticeId)
    {
        this.noticeId = noticeId;
    }

    public void setNoticeTitle(String noticeTitle)
    {
        this.noticeTitle = noticeTitle;
    }

    @Xss(message = "{r07.notice.title.xss}")
    @NotBlank(message = "{r07.notice.title.required}")
    @Size(min = 0, max = 50, message = "{r07.notice.title.length}")
    public String getNoticeTitle()
    {
        return noticeTitle;
    }

    public void setNoticeType(String noticeType)
    {
        this.noticeType = noticeType;
    }

    public String getNoticeType()
    {
        return noticeType;
    }

    public void setNoticeContent(String noticeContent)
    {
        this.noticeContent = noticeContent;
    }

    public String getNoticeContent()
    {
        return noticeContent;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    public String getStatus()
    {
        return status;
    }

    @Override
    public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
            .append("noticeId", getNoticeId())
            .append("noticeTitle", getNoticeTitle())
            .append("noticeType", getNoticeType())
            .append("noticeContent", getNoticeContent())
            .append("status", getStatus())
            .append("createBy", getCreateBy())
            .append("createTime", getCreateTime())
            .append("updateBy", getUpdateBy())
            .append("updateTime", getUpdateTime())
            .append("remark", getRemark())
            .toString();
    }
}
