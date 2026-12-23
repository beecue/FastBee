package com.fastbee.framework.web.service;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.PasswordPolicy;
import com.fastbee.common.utils.ServletUtils;
import com.fastbee.common.utils.StringUtils;
import com.fastbee.common.utils.ip.AddressUtils;
import com.fastbee.common.utils.ip.IpUtils;
import com.fastbee.system.domain.SysClient;
import com.fastbee.system.service.ISysUserService;
import eu.bitwalker.useragentutils.UserAgent;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 平台会话只使用Sa-Token；HTTP和无Servlet上下文的MQTT共用显式令牌查找。 */
@Component
public class TokenService {
    @Value("${token.header:Authorization}") private String header = "Authorization";
    @Value("${token.expireTime:30}") private int expireTime = 30;
    @Autowired private ISysUserService userService;
    @Autowired private BootstrapService bootstrapService;
    static final String BOOTSTRAP_PHASE = "install.bootstrap.phase";
    @Autowired private SysPermissionService permissionService;
    @Autowired private ClientTokenService clientTokenService;

    public LoginUser getLoginUser(HttpServletRequest request) {
        LoginUser user = getLoginUserByToken(getToken(request));
        if (user != null) user.setRequestToken(user.getToken());
        return user;
    }

    /** 不解析JWT，不回退到旧login_tokens缓存，也不依赖线程绑定的HTTP请求。 */
    public LoginUser getLoginUserByToken(String presentedToken) {
        try {
            String token = normalizeToken(presentedToken);
            if (StringUtils.isEmpty(token)) return null;
            Object id = StpUtil.getLoginIdByToken(token);
            if (id == null) return null;
            SaSession session = StpUtil.getStpLogic().getTokenSessionByToken(token, false);
            Object stored = session == null ? null : session.get(Constants.LOGIN_USER_KEY);
            if (!(stored instanceof LoginUser login) || login.getUser() == null
                    || !Objects.equals(String.valueOf(login.getUserId()), String.valueOf(id))
                    || !Objects.equals(token, login.getToken())) return null;
            SysUser current = userService.selectUserById(login.getUserId());
            if (current == null || !"0".equals(current.getStatus()) || "2".equals(current.getDelFlag())
                    || !Objects.equals(current.getPassword(), login.getUser().getPassword())) {
                delLoginUser(token);
                return null;
            }
            // 角色、菜单、数据范围与禁用/改密状态以当前数据库值为准，不信任旧缓存授权。
            login.setUser(current);
            if (!bootstrapService.restore(login, session.get(BOOTSTRAP_PHASE))) {
                delLoginUser(token);
                return null;
            }
            login.setDeptId(current.getDeptId());
            login.setPermissions(permissionService.getMenuPermission(current));
            PasswordPolicy.requiresChange(login);
            return login;

        } catch (RuntimeException e) {
            // 共享存储/用户查询不可用时有界拒绝，不记录令牌或尝试旧缓存回退。
            org.slf4j.LoggerFactory.getLogger(TokenService.class).warn("会话校验暂不可用: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    public LoginUser getLoginUserByUserId(Long userId) {
        if (userId == null) return null;
        List<String> tokens = StpUtil.getTokenValueListByLoginId(userId);
        for (int i = tokens.size() - 1; i >= 0; i--) {
            LoginUser user = getLoginUserByToken(tokens.get(i));
            if (user != null) return user;
        }
        return null;
    }

    /** 在线监控只枚举有效平台会话；独立应用凭据不混入用户登录列表。 */
    public List<LoginUser> getOnlineUsers() {
        List<LoginUser> online = new java.util.ArrayList<>();
        String prefix = StpUtil.getStpLogic().splicingKeyTokenValue("");
        for (String key : StpUtil.searchTokenValue("", 0, -1, false)) {
            if (!key.startsWith(prefix)) continue;
            LoginUser user = getLoginUserByToken(key.substring(prefix.length()));
            if (user != null) online.add(user);
        }
        return online;
    }

    public String createToken(LoginUser loginUser) {
        String phase = bootstrapService.issue(loginUser);
        PasswordPolicy.requiresChange(loginUser);
        long timeout = Boolean.TRUE.equals(loginUser.getNeverExpire()) ? -1 : expireTime * 60L;
        String token = StpUtil.createLoginSession(loginUser.getUserId(), new SaLoginParameter()
                .setIsShare(false).setTimeout(timeout).setActiveTimeout(-1));
        if (phase != null) {
            // 缺标记的引导会话恢复时一律拒绝。普通会话沿用原格式。
            StpUtil.getStpLogic().getTokenSessionByToken(token, true).set(BOOTSTRAP_PHASE, phase);
        }
        loginUser.setToken(token);
        loginUser.setRequestToken(token);
        setUserAgent(loginUser);
        refreshToken(loginUser);
        return token;
    }

    public void setLoginUser(LoginUser loginUser) { if (loginUser != null) refreshToken(loginUser); }

    public void delLoginUser(String token) {
        token = normalizeToken(token);
        if (StringUtils.isNotEmpty(token)) StpUtil.logoutByTokenValue(token);
    }

    public void verifyToken(LoginUser loginUser) {
        if (!Boolean.TRUE.equals(loginUser.getNeverExpire())
                && loginUser.getExpireTime() - System.currentTimeMillis() <= 20 * 60_000L) refreshToken(loginUser);
    }

    public void refreshToken(LoginUser loginUser) {
        String token = loginUser.getToken();
        if (StringUtils.isEmpty(token) || StpUtil.getLoginIdByToken(token) == null) return;
        long timeout = Boolean.TRUE.equals(loginUser.getNeverExpire()) ? -1 : expireTime * 60L;
        loginUser.setLoginTime(System.currentTimeMillis());
        loginUser.setExpireTime(timeout == -1 ? Long.MAX_VALUE : loginUser.getLoginTime() + timeout * 1000L);
        StpUtil.renewTimeout(token, timeout);
        SaSession session = StpUtil.getStpLogic().getTokenSessionByToken(token, true);
        session.set(Constants.LOGIN_USER_KEY, loginUser);
        session.updateTimeout(timeout);
    }

    public void setUserAgent(LoginUser loginUser) {
        HttpServletRequest request = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes() instanceof org.springframework.web.context.request.ServletRequestAttributes servlet ? servlet.getRequest() : null;
        if (request == null) return;
        UserAgent userAgent = UserAgent.parseUserAgentString(request.getHeader("User-Agent"));
        String ip = IpUtils.getIpAddr(request);
        loginUser.setIpaddr(ip);
        loginUser.setLoginLocation(AddressUtils.getRealAddressByIP(ip));
        loginUser.setBrowser(userAgent.getBrowser().getName());
        loginUser.setOs(userAgent.getOperatingSystem().getName());
    }

    public String getToken(HttpServletRequest request) {
        String token = request.getHeader(header);
        if (StringUtils.isEmpty(token) && (request.getRequestURI().contains("/v2/api-docs")
                || request.getRequestURI().contains("/v3/api-docs"))) {
            token = Optional.ofNullable(request.getCookies()).flatMap(c -> Arrays.stream(c)
                    .filter(v -> "Admin-Token".equals(v.getName())).map(Cookie::getValue).findFirst()).orElse(null);
        }
        return normalizeToken(token);
    }

    public static String normalizeToken(String token) {
        return token != null && token.startsWith(Constants.TOKEN_PREFIX)
                ? token.substring(Constants.TOKEN_PREFIX.length()) : token;
    }

    // 独立应用凭据的公开方法保留，调用单独的签名服务，不进入平台会话查找。
    public int addToken(SysUser user, SysClient client) { return clientTokenService.addToken(user, client); }
    public int updateToken(SysUser user, SysClient client) { return clientTokenService.updateToken(user, client); }
    public String createToken(LoginUser user, String secret, int timeout) { return clientTokenService.createToken(user, secret, timeout); }
    public void refreshToken(LoginUser user, int timeout) { clientTokenService.refreshToken(user, timeout); }
}
