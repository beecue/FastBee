package com.fastbee.framework.web.service;

import cn.dev33.satoken.stp.StpUtil;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.PasswordPolicy;
import com.fastbee.system.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/** 新装引导的隔离候选。N 普通、P 待改密、R 撤销中、C 结束。只允许引导过程写入。 */
@Service
public class BootstrapService {
    private final SysUserMapper users;

    public BootstrapService(SysUserMapper users) {
        this.users = users;
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new ServiceException(MessageUtils.message("operate.fail"));
        }
    }

    /** 只供已确认独占空库的安装事务调用。不得由注册、用户管理或升级入口调用。 */
    @Transactional(rollbackFor = Exception.class)
    public void createForFreshInstall(SysUser created, Long reservedId) {
        require(created != null && reservedId != null && reservedId > 0 && reservedId.equals(created.getUserId())
                && created.getUserName() != null && !created.getUserName().isBlank()
                && created.getNickName() != null && !created.getNickName().isBlank()
                && created.getDeptId() != null && created.getDeptId() > 0
                && created.getPassword() != null && !created.getPassword().isBlank()
                && "0".equals(created.getStatus()) && users.countUsersForBootstrap() == 0);
        require(users.insertUser(created) == 1 && reservedId.equals(created.getUserId()));
        require(users.markBootstrap(reservedId) == 1 && "P".equals(phase(reservedId)));
    }

    // 未知值、缺行和撤销中均拒绝。仅确切普通行沿用原有的令牌及默认口令处理。
    private String phase(Long userId) {
        require(userId != null && userId > 0);
        SysUserMapper.BootstrapState state = users.bootstrapState(userId);
        require(state != null && state.valid());
        String value = state.phase();
        require("N".equals(value) || "P".equals(value) || "C".equals(value));
        return value;
    }

    private void restrict(LoginUser login, String phase) {
        if ("P".equals(phase)) {
            require(!PasswordPolicy.isDemoAccount(login));
            login.setNeedChangePwd(true);
        }
    }

    public String issue(LoginUser login) {
        String value = phase(login.getUserId());
        if ("N".equals(value)) {
            return null;
        }
        SysUser current = users.selectUserById(login.getUserId());
        require(current != null && login.getUser() != null && login.getUserId().equals(login.getUser().getUserId())
                && login.getUserId().equals(current.getUserId()) && "0".equals(current.getStatus())
                && "0".equals(current.getDelFlag()) && current.getPassword() != null
                && current.getPassword().equals(login.getUser().getPassword()));
        restrict(login, value);
        return value;
    }

    public boolean restore(LoginUser login, Object issued) {
        String value = phase(login.getUserId());
        if ("N".equals(value)) {
            return issued == null;
        }
        if (!value.equals(issued) || !login.getUserId().equals(login.getUser().getUserId())) {
            return false;
        }
        restrict(login, value);
        return true;
    }

    /** 改密与进入 R 必须同一条条件更新提交。后续撤销失败绝不能把它回退到 P。 */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean changeIfPending(LoginUser login, String oldHash, String nextHash) {
        Long id = login.getUserId();
        String value = phase(id);
        if ("N".equals(value)) {
            return false;
        }
        // 另一个请求可能已完成改密。禁止旧 P 会话在观察到 C 后落入普通重置。
        String token = login.getToken();
        require(token != null && id.toString().equals(String.valueOf(StpUtil.getLoginIdByToken(token))));
        var active = StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        require(active != null && value.equals(active.get(TokenService.BOOTSTRAP_PHASE)));
        if ("C".equals(value)) {
            return false;
        }
        require(Boolean.TRUE.equals(login.getNeedChangePwd()) && login.getUser() != null
                && id.equals(login.getUser().getUserId()) && oldHash != null && oldHash.equals(login.getUser().getPassword())
                && nextHash != null && !nextHash.isBlank() && !Objects.equals(oldHash, nextHash));
        require(users.beginBootstrapChange(id, oldHash, nextHash) == 1);
        revokeAndFinish(id);
        return true;
    }

    /** 仅受控维护恢复。必须先复核安装身份和已提交结果，不能从 HTTP 接受恢复参数。 */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void resumeRevocation(Long id) {
        revokeAndFinish(id);
    }

    private void revokeAndFinish(Long id) {
        // 与完成条件共用数据库中的首次提交修订号。缺失、被其他改密作废或已完成均不撤销。
        require(id != null && id > 0 && users.pendingFirstChange(id) == 1);
        List<String> active = StpUtil.getTokenValueListByLoginId(id);
        require(active != null);
        for (String token : List.copyOf(active)) {
            StpUtil.logoutByTokenValue(token);
            require(StpUtil.getLoginIdByToken(token) == null);
        }
        List<String> remaining = StpUtil.getTokenValueListByLoginId(id);
        require(remaining != null && remaining.isEmpty());
        require(users.finishBootstrapChange(id) == 1 && "C".equals(phase(id)));
    }
}
