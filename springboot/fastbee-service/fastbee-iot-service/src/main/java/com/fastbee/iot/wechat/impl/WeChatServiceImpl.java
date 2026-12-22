package com.fastbee.iot.wechat.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.enums.SocialPlatformType;
import com.fastbee.common.enums.VerifyTypeEnum;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.DateUtils;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.StringUtils;
import com.fastbee.common.utils.bean.BeanUtils;
import com.fastbee.common.utils.http.HttpUtils;
import com.fastbee.common.utils.uuid.IdUtils;
import com.fastbee.common.wechat.WeChatAppResult;
import com.fastbee.common.wechat.WeChatLoginBody;
import com.fastbee.common.wechat.WeChatLoginResult;
import com.fastbee.common.wechat.WeChatMiniProgramResult;
import com.fastbee.common.wechat.WeChatUserInfo;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.iot.domain.SocialPlatform;
import com.fastbee.iot.domain.SocialUser;
import com.fastbee.iot.model.RegisterUserInput;
import com.fastbee.iot.model.RegisterUserOutput;
import com.fastbee.iot.model.login.WeChatLoginQrRes;
import com.fastbee.iot.service.ISocialLoginService;
import com.fastbee.iot.service.ISocialPlatformService;
import com.fastbee.iot.service.ISocialUserService;
import com.fastbee.iot.service.IToolService;
import com.fastbee.iot.wechat.WeChatService;
import com.fastbee.iot.wechat.vo.WxBindReqVO;
import com.fastbee.iot.wechat.vo.WxCancelBindReqVO;
import com.fastbee.system.service.ISysUserService;
import lombok.extern.slf4j.Slf4j;
import me.zhyd.oauth.model.AuthUser;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static com.fastbee.common.core.domain.AjaxResult.error;
import static com.fastbee.common.core.domain.AjaxResult.success;
import static com.fastbee.common.utils.SecurityUtils.getLoginUser;
import static com.fastbee.common.utils.SecurityUtils.getUserId;
import static com.fastbee.iot.service.impl.SocialLoginServiceImpl.WX_BIND_REDIS_KEY;

/**
 * @author fastb
 * @date 2023-08-14 9:16
 */
@Slf4j
@Service
public class WeChatServiceImpl implements WeChatService {

    @Resource
    private ISocialUserService socialUserService;
    @Resource
    private ISysUserService sysUserService;
    @Resource
    private SysLoginService sysLoginService;
    @Resource
    private ISocialPlatformService socialPlatformService;
    @Resource
    private ISocialLoginService socialLoginService;
    @Resource
    private IToolService toolService;
    @Resource
    private RedisCache redisCache;

    /**
     * 移动应用登录获取用户access_token
     */
    private static final String WE_CHAT_APP_API_CODE_TO_ACCESS_TOKEN_URL = "https://api.weixin.qq.com/sns/oauth2/access_token";

    /**
     * 小程序登录获取用户会话参数
     */
    private static final String WE_CHAT_MINI_PROGRAM_API_CODE_TO_ACCESS_TOKEN_URL = "https://api.weixin.qq.com/sns/jscode2session";

    /**
     * 微信小程序获取access_token
     */
    private static final String WE_CHAT_MINI_PROGRAM_API_TO_ACCESS_TOKEN_URL = "https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential";

    /**
     * 获取用户信息
     */
    private static final String WE_CHAT_API_TO_USER_INFO_URL = "https://api.weixin.qq.com/sns/userinfo";

    /**
     * 获取用户手机号信息
     */
    private static final String WE_CHAT_API_TO_USER_PHONE_INFO_URL = "https://api.weixin.qq.com/wxa/business/getuserphonenumber?access_token=";

    /**
     * 移动应用微信登录
     * @param weChatLoginBody 微信登录参数
     * @return String
     */
    public WeChatLoginResult mobileLogin(WeChatLoginBody weChatLoginBody, String language) {
        WeChatLoginResult weChatLoginResult = new WeChatLoginResult();
        SocialPlatformType socialPlatformType = SocialPlatformType.WECHAT_OPEN_MOBILE;
        // 查询微信平台信息
        SocialPlatform socialPlatform = socialPlatformService.selectSocialPlatformByPlatform(socialPlatformType.getSourceClient());
        if (socialPlatform == null) {
            throw new ServiceException(MessageUtils.message("wechat.please.config.open.platform"));
        }
        // 用户凭证code只能消费一次，前端调的uni.login有时会消费，然后直接就把获取到的信息传过来，不会消费的话就这里通过code拿
        if (StringUtils.isEmpty(weChatLoginBody.getAccessToken()) || StringUtils.isEmpty(weChatLoginBody.getOpenId()) || StringUtils.isEmpty(weChatLoginBody.getUnionId())) {
            WeChatAppResult weChatResult = this.getAccessTokenOpenId(weChatLoginBody.getCode(), socialPlatform);
            if (weChatResult == null || weChatResult.getErrCode() != null) {
                throw new ServiceException(MessageUtils.message("wechat.user.certificate.gain.fail"));
            }
            weChatLoginBody.setAccessToken(weChatResult.getAccessToken()).setRefreshToken(weChatResult.getRefreshToken()).setExpiresIn(weChatResult.getExpiresIn()).setOpenId(weChatResult.getOpenId()).setUnionId(weChatResult.getUnionId()).setScope(weChatResult.getScope());
        }
        Long bindSysUserId;
        // 查询用户第三方信息
        SocialUser socialUser = socialUserService.selectOneByOpenIdAndUnionId(weChatLoginBody.getOpenId(), weChatLoginBody.getUnionId());
        if (socialUser != null && socialUser.getSysUserId() != null) {
            bindSysUserId = socialUser.getSysUserId();
        } else {
            bindSysUserId = socialUserService.selectSysUserIdByUnionId(weChatLoginBody.getUnionId());
        }
        Date nowDate = DateUtils.getNowDate();
        String uuid = IdUtils.randomUUID();
        if (socialUser == null) {
            SocialUser addSocialUser = new SocialUser();
            addSocialUser.setSysUserId(bindSysUserId).setStatus(bindSysUserId == null ? "0" : "1").setUuid(uuid).setSource(socialPlatform.getPlatform().toUpperCase(Locale.ROOT)).setAccessToken(weChatLoginBody.getAccessToken()).setExpireIn(weChatLoginBody.getExpiresIn())
                    .setRefreshToken(weChatLoginBody.getRefreshToken()).setOpenId(weChatLoginBody.getOpenId()).setUnionId(weChatLoginBody.getUnionId()).setSourceClient(socialPlatform.getPlatform())
                    .setCode(weChatLoginBody.getCode());
            addSocialUser.setCreateBy("System");
            addSocialUser.setCreateTime(nowDate);
            // 获取微信用户信息
            WeChatUserInfo weChatUserInfo = getWeChatUserInfo(weChatLoginBody.getAccessToken(), weChatLoginBody.getOpenId());
            if (weChatUserInfo != null) {
                addSocialUser.setUnionId(weChatUserInfo.getUnionId()).setUsername(weChatUserInfo.getNickname())
                        .setNickname(weChatUserInfo.getNickname()).setAvatar(weChatUserInfo.getHeadImgUrl()).setGender(weChatUserInfo.getSex());
            }
            socialUserService.insertSocialUser(addSocialUser);
        } else {
            SocialUser updateSocialUser = new SocialUser();
            BeanUtils.copyProperties(socialUser, updateSocialUser);
            updateSocialUser.setUpdateBy("System");
            updateSocialUser.setSysUserId(bindSysUserId).setStatus(bindSysUserId == null ? "0" : "1").setAccessToken(weChatLoginBody.getAccessToken())
                    .setRefreshToken(weChatLoginBody.getRefreshToken()).setUuid(uuid);
            socialUserService.updateSocialUser(updateSocialUser);
        }
        // 没有绑定账号，需要去绑定系统账号,跳转到绑定页面
        if (bindSysUserId == null) {
            AuthUser authUser = new AuthUser();
            authUser.setUuid(uuid);
            authUser.setSource(socialPlatform.getPlatform());
            String bindId = socialLoginService.genBindId(authUser);
            weChatLoginResult.setBindId(bindId);
        } else {
            SysUser sysUser = sysUserService.selectUserById(bindSysUserId);
            if (sysUser == null) {
                throw new ServiceException(MessageUtils.message("user.not.exist"));
            }
            String token = sysLoginService.redirectLogin(sysUser.getUserName(), sysUser.getPassword(), language);
            weChatLoginResult.setToken(token);
        }
        return weChatLoginResult;
    }

    /**
     * 小程序微信登录
     * @param weChatLoginBody 微信登录参数
     * @return 登录结果
     */
    @Override
    public WeChatLoginResult miniLogin(WeChatLoginBody weChatLoginBody, String language) {
        // 使用微信手机号去登录不绑定微信，没有用户则用手机号自动注册一个登录，密码是手机号
        SocialPlatformType socialPlatformType = SocialPlatformType.WECHAT_OPEN_MINI_PROGRAM;
        // 查询微信平台信息
        SocialPlatform socialPlatform = socialPlatformService.selectSocialPlatformByPlatform(socialPlatformType.getSourceClient());
        if (socialPlatform == null) {
            throw new ServiceException(MessageUtils.message("wechat.please.config.open.platform.mini"));
        }
        if (StringUtils.isEmpty(weChatLoginBody.getPhoneCode())) {
            throw new ServiceException(MessageUtils.message("wechat.user.phone.certificate.gain.fail"));
        }
        String accessToken = getAccessToken(socialPlatform);
        String phoneNumber = getWechatPhoneNumber(weChatLoginBody.getPhoneCode(), accessToken);
        SysUser sysUser = sysUserService.selectUserByPhoneNumber(phoneNumber);
        String token;
        WeChatLoginResult weChatLoginResult = new WeChatLoginResult();
        if (sysUser == null) {
            // 直接用手机号注册一个新用户，密码就是手机号
            RegisterUserInput registerUserInput = new RegisterUserInput();
            registerUserInput.setUsername(phoneNumber);
            registerUserInput.setPhonenumber(phoneNumber);
            registerUserInput.setPassword(phoneNumber);
            RegisterUserOutput registerUserOutput = toolService.registerNoCaptcha(registerUserInput);
            if (StringUtils.isNotEmpty(registerUserOutput.getMsg())) {
                throw new ServiceException(registerUserOutput.getMsg());
            }
            token = sysLoginService.redirectLogin(phoneNumber, phoneNumber, language);
        } else {
            token = sysLoginService.redirectLogin(sysUser.getUserName(), sysUser.getPassword(), language);
        }
        weChatLoginResult.setToken(token);
        return weChatLoginResult;
    }

    private void miniCreateOrUpdateSocialUser(SocialUser socialUser, SocialPlatform socialPlatform, WeChatLoginBody weChatLoginBody, WeChatMiniProgramResult weChatResult, String accessToken, Long bindSysUserId) {
        Date nowDate = DateUtils.getNowDate();
        String uuid = IdUtils.randomUUID();
        if (socialUser == null) {
            SocialUser insertSocialUser = new SocialUser();
            String sourceClient = socialPlatform.getPlatform();
            insertSocialUser.setSysUserId(bindSysUserId).setStatus("1").setUuid(uuid).setSource(sourceClient.toUpperCase(Locale.ROOT)).setSourceClient(sourceClient)
                    .setAccessToken(accessToken).setOpenId(weChatResult.getOpenId()).setUnionId(weChatResult.getUnionId())
                    .setCode(weChatLoginBody.getCode()).setDelFlag("0");
            insertSocialUser.setCreateBy("System");
            insertSocialUser.setCreateTime(nowDate);
            socialUserService.insertSocialUser(insertSocialUser);
        } else {
            SocialUser updateSocialUser = new SocialUser();
            updateSocialUser.setSocialUserId(socialUser.getSocialUserId());
            updateSocialUser.setSysUserId(bindSysUserId).setStatus("1").setCode(weChatLoginBody.getCode());
            updateSocialUser.setUpdateBy("System");
            socialUserService.updateSocialUser(updateSocialUser);
        }
    }

    /**
     * 取消所有相关微信绑定
     * @param wxCancelBindReqVO 微信解绑传参类型
     * @return 结果
     */
    @Override
    public AjaxResult cancelBind(WxCancelBindReqVO wxCancelBindReqVO) {
        LoginUser loginUser = getLoginUser();
        if (loginUser == null || loginUser.getUserId() == null) {
            throw new ServiceException(MessageUtils.message("wechat.please.login"));
        }
        // 密码验证
        if (VerifyTypeEnum.PASSWORD.getVerifyType().equals(wxCancelBindReqVO.getVerifyType())) {
            if (StringUtils.isEmpty(wxCancelBindReqVO.getPassword())) {
                throw new ServiceException(MessageUtils.message("wechat.please.enter.user.password"));
            }
            Boolean validateResult = sysUserService.validatePassword(loginUser.getUser().getPassword(), wxCancelBindReqVO.getPassword());
            if (Boolean.FALSE.equals(validateResult)) {
                throw new ServiceException(MessageUtils.message("wechat.cancelBind.password.fail"));
            }
        }
        // 解绑所有微信应用
        int cancelBind = socialUserService.cancelBind(loginUser.getUserId(), SocialPlatformType.listWechatPlatform);
        return cancelBind >= 1 ? success(MessageUtils.message("unbind.success")) : AjaxResult.error(MessageUtils.message("unbind.fail"));
    }

    /**
     * 小程序、移动应用微信绑定
     * @param wxBindReqVO 微信绑定传参类型
     * @return 结果
     */
    @Override
    public AjaxResult bind(WxBindReqVO wxBindReqVO) {
        Long sysUserId = getUserId();
        if (sysUserId == null) {
            throw new ServiceException(MessageUtils.message("wechat.please.login"));
        }
        String openId = "";
        String unionId = "";
        // 区分小程序绑定还是移动应用绑定
        if (SocialPlatformType.WECHAT_OPEN_MOBILE.sourceClient.equals(wxBindReqVO.getSourceClient())) {
            if (StringUtils.isEmpty(wxBindReqVO.getOpenId()) || StringUtils.isEmpty(wxBindReqVO.getUnionId())) {
                throw new ServiceException(MessageUtils.message("wechat.please.enter.wechat.user.info"));
            }
            openId = wxBindReqVO.getOpenId();
            unionId = wxBindReqVO.getUnionId();
        } else if (SocialPlatformType.WECHAT_OPEN_MINI_PROGRAM.sourceClient.equals(wxBindReqVO.getSourceClient())) {
            if (StringUtils.isEmpty(wxBindReqVO.getCode())) {
                throw new ServiceException(MessageUtils.message("wechat.please.enter.user.certificate"));
            }
            // 查询微信平台信息
            SocialPlatform socialPlatform = socialPlatformService.selectSocialPlatformByPlatform(SocialPlatformType.WECHAT_OPEN_MINI_PROGRAM.sourceClient);
            if (socialPlatform == null) {
                throw new ServiceException(MessageUtils.message("wechat.please.config.open.platform.mini"));
            }
            WeChatMiniProgramResult weChatMiniProgramResult = this.codeToSession(wxBindReqVO.getCode(), socialPlatform);
            if (weChatMiniProgramResult == null
                    || (StringUtils.isEmpty(weChatMiniProgramResult.getOpenId()) && StringUtils.isEmpty(weChatMiniProgramResult.getUnionId()))) {
                throw new ServiceException(MessageUtils.message("wechat.gain.wechat.info.fail"));
            }
            openId = weChatMiniProgramResult.getOpenId();
            unionId = weChatMiniProgramResult.getUnionId();
        }

        SocialUser socialUser = socialUserService.selectOneByOpenIdAndUnionId(openId, unionId);
        int bindResult;
        List<SocialUser> socialUserList = socialUserService.selectBySysUserId(sysUserId);
        if (CollectionUtils.isNotEmpty(socialUserList)) {
            return success(MessageUtils.message("bind.success"));
        }
        if (socialUser != null) {
            if (socialUser.getSysUserId() != null && !sysUserId.equals(socialUser.getSysUserId())) {
                throw new ServiceException(MessageUtils.message("wechat.this.wechat.already.bind.other.account"));
            }
            SocialUser updateSocialUser = new SocialUser();
            updateSocialUser.setSocialUserId(socialUser.getSocialUserId());
            updateSocialUser.setSysUserId(sysUserId).setStatus("1");
            updateSocialUser.setUpdateBy("System");
            bindResult = socialUserService.updateSocialUser(updateSocialUser);
        } else {
            Date nowDate = DateUtils.getNowDate();
            String uuid = IdUtils.randomUUID();
            SocialUser insertSocialUser = new SocialUser();
            insertSocialUser.setSysUserId(sysUserId).setStatus("1").setUuid(uuid).setSource(wxBindReqVO.getSourceClient().toUpperCase(Locale.ROOT)).setSourceClient(wxBindReqVO.getSourceClient())
                    .setOpenId(openId).setUnionId(unionId)
                    .setDelFlag("0");
            insertSocialUser.setCreateBy("System");
            insertSocialUser.setCreateTime(nowDate);
            bindResult = socialUserService.insertSocialUser(insertSocialUser);
        }
        // 绑定
        return bindResult >= 1 ? success(MessageUtils.message("bind.success")) : AjaxResult.error(MessageUtils.message("bind.fail"));
    }

    @Override
    public AjaxResult getWxBindQr(HttpServletRequest httpServletRequest) {
        Long sysUserId = getUserId();
        if (sysUserId == null) {
            throw new ServiceException(MessageUtils.message("wechat.please.login"));
        }
        WeChatLoginQrRes weChatLoginQrRes = new WeChatLoginQrRes();
        SocialPlatform socialPlatform = socialPlatformService.selectSocialPlatformByPlatform(SocialPlatformType.WECHAT_OPEN_WEB_BIND.sourceClient);
        if (socialPlatform == null) {
            throw new ServiceException(MessageUtils.message("wechat.please.config.open.platform.web.application.personal.bind.info"));
        }
        weChatLoginQrRes.setAppid(socialPlatform.getClientId());
        weChatLoginQrRes.setScope("snsapi_login");
        weChatLoginQrRes.setState(String.valueOf(System.currentTimeMillis()));
        String wxBindId = socialLoginService.genWxBindId(sysUserId);
        String url = socialPlatform.getRedirectUri() + wxBindId;
        weChatLoginQrRes.setRedirectUri(url);
        return success(weChatLoginQrRes);
    }

    @Override
    public String wxBindCallback(String code, String state, String wxBindId, HttpServletRequest httpServletRequest, HttpServletResponse httpServletResponse) {
        SocialPlatform socialPlatform = socialPlatformService.selectSocialPlatformByPlatform(SocialPlatformType.WECHAT_OPEN_WEB_BIND.sourceClient);
        if (socialPlatform == null) {
            String serverName = httpServletRequest.getServerName();
            String url = "https://" + serverName + "/user/profile?wxBindMsgId=";
            return bindingRedirect(url, BindingResult.UNCONFIGURED, null);
        }
        String url = socialPlatform.getRedirectLoginUri();
        //获取临时票据 code
        log.info("开始处理微信绑定回调");
        if (StringUtils.isEmpty(code)) {
            return bindingRedirect(url, BindingResult.CANCEL, null);
        }
        Long sysUserId = redisCache.getCacheObject(WX_BIND_REDIS_KEY + wxBindId);
        if (sysUserId == null) {
            return bindingRedirect(url, BindingResult.EXPIRED, null);
        }
        List<SocialUser> socialUserList = socialUserService.selectBySysUserId(sysUserId);
        if (CollectionUtils.isNotEmpty(socialUserList)) {
            return bindingRedirect(url, BindingResult.ALREADY, sysUserId);
        }
        JSONObject authorization = parseBindingResponse(requestAuthorization(code, socialPlatform));
        if (authorization == null
                || !(authorization.get("access_token") instanceof String accessToken) || StringUtils.isBlank(accessToken)
                || !(authorization.get("openid") instanceof String openId) || StringUtils.isBlank(openId)
                || !(authorization.get("unionid") instanceof String unionId) || StringUtils.isBlank(unionId)
                || !optionalString(authorization, "refresh_token")) {
            return bindingRedirect(url, BindingResult.INFO_ERROR, sysUserId);
        }
        Long bindUserId = socialUserService.selectSysUserIdByUnionId(unionId);
        if (bindUserId != null && !bindUserId.equals(sysUserId)) {
            return bindingRedirect(url, BindingResult.CONFLICT, sysUserId);
        }
        SocialUser existing = socialUserService.selectOneByOpenIdAndUnionId(openId, unionId);
        if (existing != null) {
            // 归属查询只返回最近一条记录，写入前还要单独核对目标行。
            if (existing.getSysUserId() != null && !sysUserId.equals(existing.getSysUserId())) {
                return bindingRedirect(url, BindingResult.CONFLICT, sysUserId);
            }
            if (!openId.equals(existing.getOpenId()) || !unionId.equals(existing.getUnionId())) {
                return bindingRedirect(url, BindingResult.INFO_ERROR, sysUserId);
            }
        }

        JSONObject info = parseBindingResponse(requestUserInfo(accessToken, openId));
        // 用户信息可省略 unionid，显式返回时必须与授权身份完全一致。
        if (info == null || !openId.equals(info.get("openid"))
                || (info.containsKey("unionid") && !unionId.equals(info.get("unionid")))
                || !optionalString(info, "nickname") || !optionalString(info, "headimgurl")) {
            return bindingRedirect(url, BindingResult.INFO_ERROR, sysUserId);
        }

        SocialUser socialUser = new SocialUser();
        if (existing != null) {
            BeanUtils.copyProperties(existing, socialUser);
        }
        String uuid = IdUtils.randomUUID();
        Date nowDate = DateUtils.getNowDate();
        String nickname = info.getString("nickname");
        socialUser.setUuid(uuid).setAccessToken(accessToken).setRefreshToken(authorization.getString("refresh_token"))
                .setOpenId(openId).setUnionId(unionId).setSysUserId(sysUserId).setStatus("1")
                .setNickname(nickname).setUsername(nickname).setAvatar(info.getString("headimgurl"));
        // 个人中心绑定这个也做了一个配置，标识设为了 wechat_open_web_bind,但其实都属于网站应用，所以这里还是改为使用wechat_open_web这个来记录来源吧,统一为网站来源，方便查询
        socialUser.setSource(SocialPlatformType.WECHAT_OPEN_WEB.sourceClient).setSourceClient(SocialPlatformType.WECHAT_OPEN_WEB.sourceClient);
        if (socialUser.getCreateTime() == null) {
            socialUser.setCreateTime(nowDate);
            socialUser.setCreateBy("System");
        }
        socialUser.setUpdateTime(nowDate);
        socialUser.setUpdateBy("System");
        int updateResult = socialUser.getSocialUserId() == null ? socialUserService.insertSocialUser(socialUser) : socialUserService.updateSocialUser(socialUser);
        return bindingRedirect(url, updateResult >= 1 ? BindingResult.SUCCESS : BindingResult.FAILED, sysUserId);
    }

    // 与普通社交登录的错误文本隔离。仅保存固定状态和需要校验的账号，不保存回调语言或外部回执。
    private static final String BIND_RESULT_KEY = "wechat:bind:result:v1:";
    private static final int BIND_RESULT_SECONDS = 60;

    private enum BindingResult {
        UNCONFIGURED("wechat.please.config.open.platform.web.application.personal.bind.info", false),
        CANCEL("wechat.you.cancel.or.not.gain.authorization.info", false),
        EXPIRED("wechat.the.qr.code.has.expired", false),
        ALREADY("wechat.your.account.already.bind.wechat", true),
        CONFLICT("wechat.your.wechat.already.bind.other.account", true),
        INFO_ERROR("wechat.gain.wechat.info.fail", true),
        SUCCESS("bind.success", true),
        FAILED("bind.fail", true);

        private final String messageKey;
        private final boolean requiresAccount;

        BindingResult(String messageKey, boolean requiresAccount) {
            this.messageKey = messageKey;
            this.requiresAccount = requiresAccount;
        }

        private String cacheValue(Long userId) {
            return requiresAccount ? name() + ":" + userId : name();
        }
    }

    private String bindingRedirect(String url, BindingResult result, Long userId) {
        String id = IdUtils.simpleUUID();
        redisCache.setCacheObject(BIND_RESULT_KEY + id, result.cacheValue(userId), BIND_RESULT_SECONDS, TimeUnit.SECONDS);
        return url + id;
    }

    private boolean optionalString(JSONObject data, String key) {
        return data.get(key) == null || data.get(key) instanceof String;
    }

    private JSONObject parseBindingResponse(String body) {
        if (StringUtils.isBlank(body)) {
            return null;
        }
        Object parsed;
        try {
            parsed = JSON.parse(body);
        } catch (RuntimeException ignored) {
            // 外部解析异常可能携带原始响应，交由回调返回原有的失败消息标识。
            return null;
        }
        if (!(parsed instanceof JSONObject data)) {
            return null;
        }
        Object code = data.get("errcode");
        return !data.containsKey("errcode") || Integer.valueOf(0).equals(code) || "0".equals(code) ? data : null;
    }

    @Override
    public AjaxResult getWxBindMsg(String wxBindMsgId) {
        Object cached = redisCache.getCacheObject(BIND_RESULT_KEY + wxBindMsgId);
        if (cached instanceof String value) {
            Long userId = getUserId();
            // 全值比对，旧文本、无归属的成功状态和其他账号的结果均不可信。
            for (BindingResult result : BindingResult.values()) {
                if ((!result.requiresAccount || userId != null) && result.cacheValue(userId).equals(value)) {
                    String message = MessageUtils.message(result.messageKey);
                    return result == BindingResult.SUCCESS ? success(message) : error(message);
                }
            }
        }
        return error(MessageUtils.message("wechat.bind.result.unknown"));
    }

    /**
     * 移动应用获取微信用户accessToken
     * @param code 用户登录code
     * @return WeChatAppResult
     */
    private WeChatAppResult getAccessTokenOpenId(String code, SocialPlatform socialPlatform) {
        return JSON.parseObject(requestAuthorization(code, socialPlatform), WeChatAppResult.class);
    }

    private String requestAuthorization(String code, SocialPlatform socialPlatform) {
        String url = WE_CHAT_APP_API_CODE_TO_ACCESS_TOKEN_URL + "?appid=" + socialPlatform.getClientId() + "&secret=" + socialPlatform.getSecretKey() + "&code=" + code + "&grant_type=authorization_code";
        return HttpUtils.sendGet(url);
    }

    /**
     * 移动应用获取微信用户信息
     * @param accessToken 接口调用凭证
     * @param openId 用户唯一标识
     * @return WeChatUserInfo
     */
    private WeChatUserInfo getWeChatUserInfo(String accessToken, String openId) {
        return JSON.parseObject(requestUserInfo(accessToken, openId), WeChatUserInfo.class);
    }

    private String requestUserInfo(String accessToken, String openId) {
        String url = WE_CHAT_API_TO_USER_INFO_URL + "?access_token=" + accessToken + "&openid=" + openId;
        return HttpUtils.sendGet(url);
    }

    /**
     * 小程序获取微信用户登录信息
     * @param code 用户凭证
     * @param socialPlatform 登录平台
     * @return 结果
     */
    private WeChatMiniProgramResult codeToSession(String code, SocialPlatform socialPlatform) {
        String url = WE_CHAT_MINI_PROGRAM_API_CODE_TO_ACCESS_TOKEN_URL + "?appid=" + socialPlatform.getClientId() + "&secret=" + socialPlatform.getSecretKey() + "&js_code=" + code + "&grant_type=authorization_code";
        String s = HttpUtils.sendGet(url);
        return JSON.parseObject(s, WeChatMiniProgramResult.class);
    }

    /**
     * 小程序获取微信用户手机号
     * @param code 凭证
     * @return 手机号信息
     */
    private String getWechatPhoneNumber(String code, String accessToken) {
        String url = WE_CHAT_API_TO_USER_PHONE_INFO_URL + accessToken;
        HashMap<String, String> map = new HashMap<>();
        map.put("code", code);
        String s = HttpUtils.sendPost(url, JSONObject.toJSONString(map));
        JSONObject result = parseMiniResponse(s);
        if (result == null || !"0".equals(result.getString("errcode"))
                || !(result.get("phone_info") instanceof JSONObject info)
                || !(info.get("phoneNumber") instanceof String number) || StringUtils.isBlank(number)) {
            throw new ServiceException(MessageUtils.message("wechat.user.phone.certificate.gain.fail"));
        }
        return number;
    }

    /**
     * 小程序获取微信用户accessToken
     * @param socialPlatform 用户登录code
     * @return 小程序接口调用凭据
     */
    private String getAccessToken(SocialPlatform socialPlatform) {
        String url = WE_CHAT_MINI_PROGRAM_API_TO_ACCESS_TOKEN_URL + "&appid=" + socialPlatform.getClientId() + "&secret=" + socialPlatform.getSecretKey();
        String s = HttpUtils.sendGet(url);
        JSONObject result = parseMiniResponse(s);
        // 成功响应可省略错误码，有明确错误时即使附带凭据也不能继续。
        if (result == null || (result.containsKey("errcode") && !"0".equals(result.getString("errcode")))
                || !(result.get("access_token") instanceof String token) || StringUtils.isBlank(token)) {
            throw new ServiceException(MessageUtils.message("wechat.user.certificate.gain.fail"));
        }
        return token;
    }

    private JSONObject parseMiniResponse(String body) {
        if (StringUtils.isBlank(body)) {
            return null;
        }
        try {
            return JSON.parseObject(body);
        } catch (RuntimeException ignored) {
            // 解析异常可能包含外部原文。由调用方按失败阶段生成本地化业务错误。
            return null;
        }
    }
}
