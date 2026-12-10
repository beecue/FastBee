package com.fastbee.framework.web.service;

import com.fastbee.common.constant.CacheConstants;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.utils.uuid.IdUtils;
import com.fastbee.system.domain.SysClient;
import com.fastbee.system.service.ISysClientService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;

/** 独立应用凭据使用调用方密钥签名，保持既有外部契约，不接受为平台登录会话。 */
@Slf4j
@Component
public class ClientTokenService {
    private static final long MILLIS_MINUTE = 60_000L;
    @Autowired private RedisCache redisCache;
    @Autowired private ISysClientService sysClientService;
    @Autowired private UserDetailsServiceImpl userDetailsServiceImpl;
    public int addToken(SysUser user, SysClient sysClient) {
        LoginUser userDetails = userDetailsServiceImpl.createLoginUser(user);
        LoginUser loginUser = (LoginUser) userDetails;
        sysClient.setToken(Constants.TOKEN_PREFIX + createToken(loginUser, sysClient.getClientSecret(), Math.toIntExact(sysClient.getTimeout())));
        return sysClientService.insertSysClient(sysClient);
    }

    public int updateToken(SysUser loginuser, SysClient sysClient) {
        LoginUser user;
        Claims claims = parseToken(sysClient);
        if (claims == null) {
            LoginUser userDetails = userDetailsServiceImpl.createLoginUser(loginuser);
            user = (LoginUser) userDetails;
            sysClient.setToken(Constants.TOKEN_PREFIX + createToken(user, sysClient.getClientSecret(), Math.toIntExact(sysClient.getTimeout())));
        } else {
            // 解析对应的权限以及用户信息
            String uuid = (String) claims.get(Constants.LOGIN_USER_KEY);
            String userKey = getTokenKey(uuid);
            user = redisCache.getCacheObject(userKey);
            if (user == null) {
                LoginUser userDetails = userDetailsServiceImpl.createLoginUser(loginuser);
                user = (LoginUser) userDetails;
            }
            log.debug("loginUser:{}", user);
            if (sysClient.getEnable() != null && "1".equals(sysClient.getEnable())) {
                delLoginUser(uuid);
                sysClient.setToken(Constants.TOKEN_PREFIX + createToken(user, sysClient.getClientSecret(), Math.toIntExact(sysClient.getTimeout())));
            } else if ("0".equals(sysClient.getEnable())) {
                delLoginUser(uuid);
            }
        }
        return sysClientService.updateSysClient(sysClient);
    }

    public String createToken(LoginUser loginUser, String secret, int expireTime) {
        com.fastbee.common.utils.PasswordPolicy.requiresChange(loginUser);
        String token = IdUtils.fastUUID();
        loginUser.setToken(token);
        
        refreshToken(loginUser, expireTime);

        Map<String, Object> claims = new HashMap<>();
        claims.put(Constants.LOGIN_USER_KEY, token);
        return createToken(claims, secret);
    }

    public void refreshToken(LoginUser loginUser, int expireTime) {
        loginUser.setLoginTime(System.currentTimeMillis());
        loginUser.setExpireTime(loginUser.getLoginTime() + expireTime * MILLIS_MINUTE);
        // 根据uuid将loginUser缓存
        String userKey = getTokenKey(loginUser.getToken());
        redisCache.setCacheObject(userKey, loginUser, expireTime, TimeUnit.MINUTES);
        // 使用token作为用户信息缓存key，多端不能同步最新信息，需要重新登录，因此添加一个使用用户id作为缓存key
        String userIdKey = getUserIdKey(loginUser.getUserId());
        redisCache.setCacheObject(userIdKey, loginUser, expireTime, TimeUnit.MINUTES);
    }

    private String createToken(Map<String, Object> claims, String secret) {
        String token = Jwts.builder()
                .setClaims(claims)
                .signWith(SignatureAlgorithm.HS512, secret).compact();
        return token;
    }

    private Claims parseToken(SysClient sysClient) {
        if (sysClient.getClientSecret() != null && !Objects.equals(sysClient.getToken(), "")) {
            return Jwts.parser()
                    .setSigningKey(sysClient.getClientSecret())
                    .parseClaimsJws(sysClient.getToken().substring(Constants.TOKEN_PREFIX.length()))
                    .getBody();
        } else {
            return null;
        }
    }

    private String getTokenKey(String uuid) {
        return CacheConstants.LOGIN_TOKEN_KEY + uuid;
    }

    private String getUserIdKey(Long userId) {
        return CacheConstants.LOGIN_USERID_KEY + userId;
    }

    private void delLoginUser(String token) {
        if (token != null) redisCache.deleteObject(getTokenKey(token));
    }
}
