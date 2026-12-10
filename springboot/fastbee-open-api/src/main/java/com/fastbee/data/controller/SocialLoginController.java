package com.fastbee.data.controller;

import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.model.BindLoginBody;
import com.fastbee.common.core.domain.model.BindRegisterBody;
import com.fastbee.iot.service.ISocialLoginService;
import me.zhyd.oauth.model.AuthCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

import static com.fastbee.common.constant.Constants.LANGUAGE;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 第三方登录接口Controller
 *
 * @author json
 * @date 2022-04-12
 */
@Tag(name = "第三方登录接口")
@RestController
@RequestMapping("/auth")
public class SocialLoginController {

    @Autowired
    private ISocialLoginService iSocialLoginService;


    @GetMapping("/render/{source}")
    @Operation(summary = "微信登录跳转二维码")
    @Parameter(name = "source", description = "登录类型", required = true, in = ParameterIn.PATH, schema = @Schema(implementation = String.class))
    public void renderAuth(HttpServletResponse httpServletResponse, HttpServletRequest httpServletRequest, @PathVariable String source) throws IOException {
        // 生成授权页面
        httpServletResponse.sendRedirect(iSocialLoginService.renderAuth(source, httpServletRequest));
    }

    @GetMapping("/callback/{source}")
    @Operation(summary = "微信登录扫码回调api")
    @Parameter(name = "source", description = "平台来源", required = true, in = ParameterIn.PATH, schema = @Schema(implementation = String.class))
    public void login(@PathVariable("source") String source, AuthCallback authCallback, HttpServletResponse httpServletResponse, HttpServletRequest httpServletRequest) throws IOException {
        //回调接口
        httpServletResponse.sendRedirect(iSocialLoginService.callback(source, authCallback, httpServletRequest));
    }

    @GetMapping("/checkBindId/{bindId}")
    @Operation(summary = "检查bindId")
    @Parameter(name = "bindId", description = "绑定ID", required = true, in = ParameterIn.PATH, schema = @Schema(implementation = String.class))
    public AjaxResult checkBindId(@PathVariable String bindId) {
        return iSocialLoginService.checkBindId(bindId);
    }

    @GetMapping("/getErrorMsg/{errorId}")
    @Operation(summary = "获取errorMsg")
    @Parameter(name = "errorId", description = "错误提示ID", required = true, in = ParameterIn.PATH, schema = @Schema(implementation = String.class))
    public AjaxResult getErrorMsg(@PathVariable String errorId) {
        return iSocialLoginService.getErrorMsg(errorId);
    }

    /**
     * 已经绑定账户，跳转登录接口
     *
     * @param loginId
     * @return
     */
    @GetMapping("/login/{loginId}")
    @Operation(summary = "跳转登录api")
    @Parameter(name = "loginId", description = "登录Id", required = true, in = ParameterIn.PATH, schema = @Schema(implementation = String.class))
    public AjaxResult socialLogin(HttpServletRequest request, @PathVariable String loginId) {
        // 生成授权页面
        return iSocialLoginService.socialLogin(loginId, request.getHeader(LANGUAGE));
    }

    /**
     * 登录方法
     *
     * @param bindLoginBody 绑定登录信息
     * @return 结果
     */
    @Operation(summary = "绑定登录方法")
    @PostMapping("/bind/login")
    public AjaxResult bindLogin(HttpServletRequest request, @RequestBody BindLoginBody bindLoginBody) {
        return iSocialLoginService.bindLogin(bindLoginBody, request.getHeader(LANGUAGE));
    }

    /**
     * 注册绑定接口
     *
     * @param bindRegisterBody 注册信息
     * @return 注册绑定信息
     */
    @Operation(summary = "注册绑定")
    @PostMapping("/bind/register")
    public AjaxResult bindRegister(HttpServletRequest request, @RequestBody BindRegisterBody bindRegisterBody) {
        return iSocialLoginService.bindRegister(bindRegisterBody, request.getHeader(LANGUAGE));
    }

}



