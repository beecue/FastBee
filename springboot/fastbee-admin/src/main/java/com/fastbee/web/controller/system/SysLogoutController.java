package com.fastbee.web.controller.system;

import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.framework.manager.AsyncManager;
import com.fastbee.framework.manager.factory.AsyncFactory;
import com.fastbee.framework.web.service.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 原安全过滤链退出端点的显式替代，保持响应和审计语义。 */
@RestController
public class SysLogoutController {
    @Autowired private TokenService tokenService;
    @RequestMapping("/logout")
    public AjaxResult logout(HttpServletRequest request) {
        LoginUser user = tokenService.getLoginUser(request);
        if (user != null) {
            tokenService.delLoginUser(user.getToken());
            AsyncManager.me().execute(AsyncFactory.recordLogininfor(user.getUsername(), Constants.LOGOUT, MessageUtils.message("user.logout.success")));
        }
        return AjaxResult.success(MessageUtils.message("user.logout.success"));
    }
}
