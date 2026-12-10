package com.fastbee.data.controller.translate;


import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fastbee.common.core.domain.CommonResult;
import com.fastbee.common.core.page.TableDataInfo;
import com.fastbee.common.core.controller.BaseController;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.system.domain.AppLanguage;
import com.fastbee.system.domain.vo.AppLanguageVO;
import com.fastbee.system.service.IAppLanguageService;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;


/**
 * app语言Controller
 */
@RestController
@RequestMapping("/app/language")
@Tag(name = "APP语言")
public class AppLanguageController extends BaseController
{
    @Resource
    private IAppLanguageService appLanguageService;

    /**
     * 查询app语言列表
     */
    //@SaCheckPermission("app:language:list")
    @GetMapping("/list")
    @Operation(summary = "查询app语言列表")
    public TableDataInfo list(AppLanguage appLanguage)
    {
        Page<AppLanguageVO> voPage = appLanguageService.pageAppLanguageVO(appLanguage);
        return getDataTable(voPage.getRecords(), voPage.getTotal());
    }

    /**
     * 导出app语言列表
     */
    @SaCheckPermission("app:language:export")
    @PostMapping("/export")
    public void export(HttpServletResponse response, AppLanguage appLanguage)
    {
        Page<AppLanguageVO> voPage = appLanguageService.pageAppLanguageVO(appLanguage);
        ExcelUtil<AppLanguageVO> util = new ExcelUtil<AppLanguageVO>(AppLanguageVO.class);
        util.exportExcel(response, voPage.getRecords(), "app语言数据");
    }

    /**
     * 获取app语言详细信息
     */
    //@SaCheckPermission("app:language:query")
    @GetMapping(value = "/{id}")
    @Operation(summary = "获取app语言详细信息")
    public CommonResult getInfo(@PathVariable("id") Long id)
    {
        return CommonResult.success(appLanguageService.selectAppLanguageById(id));
    }

    /**
     * 新增app语言
     */
    @SaCheckPermission("app:language:add")
    @PostMapping
    public CommonResult add(@RequestBody AppLanguage appLanguage)
    {
        appLanguage.setCreateBy(getUsername());
        return CommonResult.success(appLanguageService.insertAppLanguage(appLanguage));
    }

    /**
     * 修改app语言
     */
    @SaCheckPermission("app:language:edit")
    @PutMapping
    public CommonResult edit(@RequestBody AppLanguage appLanguage)
    {
        return CommonResult.success(appLanguageService.updateAppLanguage(appLanguage));
    }

    /**
     * 删除app语言
     */
    @SaCheckPermission("app:language:remove")
	@DeleteMapping("/{ids}")
    public CommonResult remove(@PathVariable Long[] ids)
    {
        return CommonResult.success(appLanguageService.deleteAppLanguageByIds(ids));
    }
}
