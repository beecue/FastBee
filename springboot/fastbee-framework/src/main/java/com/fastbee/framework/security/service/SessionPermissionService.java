package com.fastbee.framework.security.service;

import cn.dev33.satoken.stp.StpInterface;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.SecurityUtils;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 将现有菜单/角色模型接入Sa-Token，不改变数据权限和IoT归属规则。 */
@Component
public class SessionPermissionService implements StpInterface {
    private LoginUser current(Object loginId) {
        LoginUser user = SecurityUtils.getLoginUser();
        return Objects.equals(String.valueOf(loginId), String.valueOf(user.getUserId())) ? user : null;
    }
    @Override public List<String> getPermissionList(Object loginId, String loginType) {
        LoginUser user = current(loginId);
        List<String> permissions = new ArrayList<>();
        if (user != null && user.getPermissions() != null) permissions.addAll(user.getPermissions());
        if (permissions.contains(Constants.ALL_PERMISSION)) permissions.add("*");
        return permissions;
    }
    @Override public List<String> getRoleList(Object loginId, String loginType) {
        LoginUser user = current(loginId);
        List<String> roles = new ArrayList<>();
        if (user != null && user.getUser() != null) {
            if (user.getUser().getRoles() != null) user.getUser().getRoles().forEach(role -> {
                if ("0".equals(role.getStatus())) roles.add(role.getRoleKey());
            });
            if (user.getUser().isAdmin() || roles.contains(Constants.SUPER_ADMIN)) roles.add("*");
        }
        return roles;
    }
}
