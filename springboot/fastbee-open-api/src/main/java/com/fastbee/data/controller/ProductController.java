package com.fastbee.data.controller;

import com.fastbee.common.annotation.Log;
import com.fastbee.common.core.controller.BaseController;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.page.TableDataInfo;
import com.fastbee.common.enums.BusinessType;
import com.fastbee.common.utils.poi.ExcelUtil;
import com.fastbee.data.acl.IotDataAccessGuard;
import com.fastbee.iot.domain.Product;
import com.fastbee.iot.model.ChangeProductStatusModel;
import com.fastbee.iot.model.IdAndName;
import com.fastbee.iot.service.IProductService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 产品Controller
 *
 * @author kerwincui
 * @date 2021-12-16
 */
@Tag(name = "产品管理")
@RestController
@RequestMapping("/iot/product")
public class ProductController extends BaseController
{
    @Autowired
    private IProductService productService;

    @Autowired
    private IotDataAccessGuard accessGuard;

    /**
     * 查询产品列表
     */
    @SaCheckPermission("iot:product:list")
    @GetMapping("/list")
    @Operation(summary = "产品分页列表")
    public TableDataInfo list(Product product)
    {
        startPage();
        return getDataTable(productService.selectProductList(product));
    }

    @SaCheckPermission(value = {"iot:product:list", "iot:device:add", "iot:device:edit", "iot:script:add", "iot:script:edit", "iot:video:add", "iot:video:edit"}, mode = SaMode.OR)
    @GetMapping("/options")
    @Operation(summary = "查询业务可选产品")
    public TableDataInfo options(Product product)
    {
        startPage();
        return getDataTable(productService.selectAvailableProductList(product));
    }

    /**
     * 查询产品简短列表
     */
    @SaCheckPermission("iot:product:list")
    @GetMapping("/shortList")
    @Operation(summary = "产品简短列表")
    public AjaxResult shortList(Product product)
    {

        List<IdAndName>  list = productService.selectProductShortList();
        return AjaxResult.success(list);
    }

    /**
     * 导出产品列表
     */
    @SaCheckPermission("iot:product:export")
    @Log(title = "产品", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    @Operation(summary = "导出产品")
    public void export(HttpServletResponse response, Product product)
    {
        List<Product> list = productService.selectProductList(product);
        ExcelUtil<Product> util = new ExcelUtil<Product>(Product.class);
        util.exportExcel(response, list, "产品数据");
    }

    /**
     * 获取产品详细信息
     */
    @SaCheckPermission("iot:product:query")
    @GetMapping(value = "/{productId}")
    @Operation(summary = "获取产品详情")
    public AjaxResult getInfo(@PathVariable("productId") Long productId)
    {
        Product product = productService.selectProductByProductId(productId);
        accessGuard.assertProductAccessible(product);
        return AjaxResult.success(product);
    }

    /**
     * 新增产品
     */
    @SaCheckPermission("iot:product:add")
    @Log(title = "添加产品", businessType = BusinessType.INSERT, isSaveResponseData = false,
            excludeParamNames = {"mqttAccount", "mqttPassword", "mqttSecret"})
    @PostMapping
    @Operation(summary = "添加产品")
    public AjaxResult add(@RequestBody Product product)
    {
        return AjaxResult.success(productService.insertProduct(product));
    }

    /**
     * 修改产品
     */
    @SaCheckPermission("iot:product:edit")
    @Log(title = "修改产品", businessType = BusinessType.UPDATE,
            excludeParamNames = {"mqttAccount", "mqttPassword", "mqttSecret"})
    @PutMapping
    @Operation(summary = "修改产品")
    public AjaxResult edit(@RequestBody Product product)
    {
        accessGuard.assertProductAccessible(product.getProductId());
        return toAjax(productService.updateProduct(product));
    }

    /**
     * 获取产品下面的设备数量
     */
    @SaCheckPermission("iot:product:query")
    @GetMapping("/deviceCount/{productId}")
    @Operation(summary = "获取产品下面的设备数量")
    public AjaxResult deviceCount(@PathVariable Long productId)
    {
        accessGuard.assertProductAccessible(productId);
        return AjaxResult.success(productService.selectDeviceCountByProductId(productId));
    }

    /**
     * 发布产品
     */
    @SaCheckPermission("iot:product:add")
    @Log(title = "更新产品状态", businessType = BusinessType.UPDATE)
    @PutMapping("/status")
    @Operation(summary = "更新产品状态")
    public AjaxResult changeProductStatus(@RequestBody ChangeProductStatusModel model)
    {
        accessGuard.assertProductAccessible(model.getProductId());
        return productService.changeProductStatus(model);
    }

    /**
     * 删除产品
     */
    @SaCheckPermission("iot:product:remove")
    @Log(title = "产品", businessType = BusinessType.DELETE)
	@DeleteMapping("/{productIds}")
    @Operation(summary = "批量删除产品")
    public AjaxResult remove(@PathVariable Long[] productIds)
    {
        for (Long productId : productIds) {
            accessGuard.assertProductAccessible(productId);
        }
        return productService.deleteProductByProductIds(productIds);
    }


    /**
     * 查询采集点模板关联的所有产品
     */
    @SaCheckPermission("iot:product:list")
    @GetMapping("/queryByTemplateId")
    @Operation(summary = "查询采集点模板id关联的所有产品")
    public AjaxResult queryByTemplateId(@RequestParam Long templateId){
        return AjaxResult.success(productService.selectByTempleId(templateId));
    }
}
