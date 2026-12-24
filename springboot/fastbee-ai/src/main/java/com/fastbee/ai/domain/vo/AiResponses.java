package com.fastbee.ai.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 说明 AjaxResult 的实际 JSON 结构。仅用于接口文档，运行时沿用项目统一响应。 */
@Schema(name = "AiResponse", description = "成功或建流前的 JSON 拒绝，业务状态见 code")
public class AiResponses {
    @Schema(description = "业务码，200 成功，401 未登录，403 无权限，500 业务错误")
    public int code;
    @Schema(description = "按请求语言返回的提示")
    public String msg;
    @Schema(description = "仅业务失败时提供的固定错误码，不包含内部异常")
    public String errorCode;
    @Schema(description = "首次登录须改密时为 true")
    public Boolean needChangePwd;

    /** 不含凭据的厂商列表。 */
    @Schema(name = "AiProviderListResponse")
    public static class Providers extends AiResponses { public List<AiProviderVO> data; }

    /** 单一厂商的脱敏信息。 */
    @Schema(name = "AiProviderResponse")
    public static class Provider extends AiResponses { public AiProviderVO data; }

    /** 文本模型列表。 */
    @Schema(name = "AiModelListResponse")
    public static class Models extends AiResponses { public List<AiModelVO> data; }

    /** 文本模型详情。 */
    @Schema(name = "AiModelResponse")
    public static class Model extends AiResponses { public AiModelVO data; }

    /** 本人会话分页。 */
    @Schema(name = "AiChatPageResponse")
    public static class Sessions extends AiResponses { public AiChatPageVO data; }

    /** 本人的可见消息。 */
    @Schema(name = "AiChatMessagesResponse")
    public static class Messages extends AiResponses { public List<AiChatMessageVO> data; }
}
