package com.fastbee.data.controller.translate;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fastbee.common.constant.HttpStatus;
import com.fastbee.common.core.domain.CommonResult;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.page.TableDataInfo;
import com.fastbee.common.core.controller.BaseController;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.framework.interceptor.RequestLanguage;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.system.domain.AppPreferences;
import com.fastbee.system.domain.vo.AppPreferencesVO;
import com.fastbee.system.service.IAppPreferencesService;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;


/**
 * APP用户偏好设置Controller

 */
@RestController
@RequestMapping("/app/preferences")
@Tag(name = "APP用户偏好设置")
public class AppPreferencesController extends BaseController
{
    @Resource
    private IAppPreferencesService appPreferencesService;

    @Resource
    private TokenService tokenService;

    /**
     * 查询APP用户偏好设置列表
     */
    @SaCheckPermission("iot:preferences:list")
    @GetMapping("/list")
    public TableDataInfo list(AppPreferences appPreferences)
    {
        Page<AppPreferencesVO> voPage = appPreferencesService.pageAppPreferencesVO(appPreferences);
        return getDataTable(voPage.getRecords(), voPage.getTotal());
    }

    /**
     * 导出APP用户偏好设置列表
     */
    @SaCheckPermission("iot:preferences:export")
    @PostMapping("/export")
    public void export(HttpServletResponse response, AppPreferences appPreferences)
    {
        Page<AppPreferencesVO> voPage = appPreferencesService.pageAppPreferencesVO(appPreferences);
        ExcelUtil<AppPreferencesVO> util = new ExcelUtil<AppPreferencesVO>(AppPreferencesVO.class);
        util.exportExcel(response, voPage.getRecords(), "APP用户偏好设置数据");
    }

    /**
     * 获取APP用户偏好设置详细信息
     */
    @SaCheckPermission("iot:preferences:query")
    @GetMapping(value = "/{userId}")
    public CommonResult getInfo(@PathVariable("userId") Long userId)
    {
        if (userId == null) {
            userId = SecurityUtils.getUserId();
        }
        return CommonResult.success(appPreferencesService.selectAppPreferencesByUserId(userId));
    }

    /**
     * 新增APP用户偏好设置
     */
    //@SaCheckPermission("iot:preferences:add")
    @PostMapping("/addOrUpdate")
    @Operation(summary = "新增或者更新APP用户偏好设置")
    public CommonResult add(@RequestBody AppPreferences appPreferences)
    {
        // 只同步本次请求所属的登录对象，不使用按用户缓存的其他终端对象。
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (appPreferences.getLanguage() != null) {
            appPreferences.setLanguage(RequestLanguage.normalize(appPreferences.getLanguage()).toLanguageTag());
        }
        int affected;
        try {
            affected = appPreferencesService.addOrUpdate(appPreferences);
        } catch (ServiceException e) {
            return CommonResult.error(e.getCode() == null ? HttpStatus.ERROR : e.getCode(), e.getMessage());
        } catch (DataAccessException | TransactionException e) {
            logger.error("保存用户偏好失败", e);
            return CommonResult.error(HttpStatus.ERROR, MessageUtils.message("preferences.save.failed"));
        }
        // 服务事务已提交或已核实值相同。时区等非语言补丁不清空登录语言。
        if (appPreferences.getLanguage() != null) {
            String previous = loginUser.getLanguage();
            loginUser.setLanguage(appPreferences.getLanguage());
            try {
                tokenService.setLoginUser(loginUser);
            } catch (RuntimeException e) {
                loginUser.setLanguage(previous);
                logger.error("偏好已保存，刷新当前登录语言失败", e);
                return CommonResult.error(HttpStatus.ERROR, MessageUtils.message("preferences.sync.failed"));
            }
        }
        CommonResult<Integer> result = CommonResult.success(affected);
        if (affected == 0) {
            result.setMsg(MessageUtils.message("preferences.unchanged"));
        }
        return result;
    }

    /**
     * 修改APP用户偏好设置
     */
    @SaCheckPermission("iot:preferences:edit")
    @PutMapping
    public CommonResult edit(@RequestBody AppPreferences appPreferences)
    {
        return CommonResult.success(appPreferencesService.updateAppPreferences(appPreferences));
    }

    /**
     * 删除APP用户偏好设置
     */
    @SaCheckPermission("iot:preferences:remove")
	@DeleteMapping("/{userIds}")
    public CommonResult remove(@PathVariable Long[] userIds)
    {
        return CommonResult.success(appPreferencesService.deleteAppPreferencesByUserIds(userIds));
    }
}
