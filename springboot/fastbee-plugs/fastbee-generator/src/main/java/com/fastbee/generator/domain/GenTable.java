package com.fastbee.generator.domain;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import org.apache.commons.lang3.ArrayUtils;
import com.fastbee.common.constant.GenConstants;
import com.fastbee.common.core.domain.BaseEntity;
import com.fastbee.common.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 业务表 gen_table
 * 
 * @author ruoyi
 */
@Schema(name = "GenTable", description = "业务表 gen_table")
@TableName("gen_table")
public class GenTable extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 编号 */
    @Schema(description = "编号")
    @TableId(value = "table_id")
    private Long tableId;

    /**
     * 数据源名称
     */
    @Schema(description = "数据源名称")
    @NotBlank(message = "{r07.gen.source.required}")
    private String dataName;


    /** 表名称 */
    @Schema(description = "表名称", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.table.required}")
    private String tableName;

    /** 表描述 */
    @Schema(description = "表描述", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.description.required}")
    private String tableComment;

    /** 关联父表的表名 */
    @Schema(description = "关联父表的表名")
    private String subTableName;

    /** 本表关联父表的外键名 */
    @Schema(description = "本表关联父表的外键名")
    private String subTableFkName;

    /** 实体类名称(首字母大写) */
    @Schema(description = "实体类名称(首字母大写)", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.class.required}")
    private String className;

    /** 使用的模板（crud单表操作 tree树表操作 sub主子表操作） */
    @Schema(description = "使用的模板" + "；" + "（crud单表操作 tree树表操作 sub主子表操作）")
    private String tplCategory;

    /** 生成包路径 */
    @Schema(description = "生成包路径", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.package.required}")
    private String packageName;

    /** 生成模块名 */
    @Schema(description = "生成模块名", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.module.required}")
    private String moduleName;

    /** 生成业务名 */
    @Schema(description = "生成业务名", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.business.required}")
    private String businessName;

    /** 生成功能名 */
    @Schema(description = "生成功能名", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.function.required}")
    private String functionName;

    /** 生成作者 */
    @Schema(description = "生成作者", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "{r07.gen.author.required}")
    private String functionAuthor;

    /** 生成代码方式（0zip压缩包 1自定义路径） */
    @Schema(description = "生成代码方式" + "；" + "（0zip压缩包 1自定义路径）")
    private String genType;

    /** 生成路径（不填默认项目路径） */
    @Schema(description = "生成路径")
    private String genPath;

    /** 主键信息 */
    @Schema(description = "主键信息")
    private GenTableColumn pkColumn;

    /** 子表信息 */
    @Schema(description = "子表信息")
    private GenTable subTable;

    /** 表列信息 */
    @Schema(description = "表列信息")
    @Valid
    private List<GenTableColumn> columns;

    /** 其它生成选项 */
    @Schema(description = "其它生成选项")
    private String options;

    /** 树编码字段 */
    @Schema(description = "树编码字段")
    private String treeCode;

    /** 树父编码字段 */
    @Schema(description = "树父编码字段")
    private String treeParentCode;

    /** 树名称字段 */
    @Schema(description = "树名称字段")
    private String treeName;

    /** 上级菜单ID字段 */
    @Schema(description = "上级菜单ID字段")
    private String parentMenuId;

    /** 上级菜单名称字段 */
    @Schema(description = "上级菜单名称字段")
    private String parentMenuName;

    /*
     * 菜单id列表
     */
    @TableField(exist = false)
    private List<Long> menuIds;

    public List<Long> getMenuIds() {
        return menuIds;
    }

    public void setMenuIds(List<Long> menuIds) {
        this.menuIds = menuIds;
    }

    public Long getTableId()
    {
        return tableId;
    }

    public void setTableId(Long tableId)
    {
        this.tableId = tableId;
    }

    public String getTableName()
    {
        return tableName;
    }

    public void setTableName(String tableName)
    {
        this.tableName = tableName;
    }

    public String getTableComment()
    {
        return tableComment;
    }

    public void setTableComment(String tableComment)
    {
        this.tableComment = tableComment;
    }

    public String getSubTableName()
    {
        return subTableName;
    }

    public void setSubTableName(String subTableName)
    {
        this.subTableName = subTableName;
    }

    public String getSubTableFkName()
    {
        return subTableFkName;
    }

    public void setSubTableFkName(String subTableFkName)
    {
        this.subTableFkName = subTableFkName;
    }

    public String getClassName()
    {
        return className;
    }

    public void setClassName(String className)
    {
        this.className = className;
    }

    public String getTplCategory()
    {
        return tplCategory;
    }

    public void setTplCategory(String tplCategory)
    {
        this.tplCategory = tplCategory;
    }

    public String getPackageName()
    {
        return packageName;
    }

    public void setPackageName(String packageName)
    {
        this.packageName = packageName;
    }

    public String getModuleName()
    {
        return moduleName;
    }

    public void setModuleName(String moduleName)
    {
        this.moduleName = moduleName;
    }

    public String getBusinessName()
    {
        return businessName;
    }

    public void setBusinessName(String businessName)
    {
        this.businessName = businessName;
    }

    public String getFunctionName()
    {
        return functionName;
    }

    public void setFunctionName(String functionName)
    {
        this.functionName = functionName;
    }

    public String getFunctionAuthor()
    {
        return functionAuthor;
    }

    public void setFunctionAuthor(String functionAuthor)
    {
        this.functionAuthor = functionAuthor;
    }

    public String getGenType()
    {
        return genType;
    }

    public void setGenType(String genType)
    {
        this.genType = genType;
    }

    public String getGenPath()
    {
        return genPath;
    }

    public void setGenPath(String genPath)
    {
        this.genPath = genPath;
    }

    public GenTableColumn getPkColumn()
    {
        return pkColumn;
    }

    public void setPkColumn(GenTableColumn pkColumn)
    {
        this.pkColumn = pkColumn;
    }

    public GenTable getSubTable()
    {
        return subTable;
    }

    public void setSubTable(GenTable subTable)
    {
        this.subTable = subTable;
    }

    public List<GenTableColumn> getColumns()
    {
        return columns;
    }

    public void setColumns(List<GenTableColumn> columns)
    {
        this.columns = columns;
    }

    public String getOptions()
    {
        return options;
    }

    public void setOptions(String options)
    {
        this.options = options;
    }

    public String getTreeCode()
    {
        return treeCode;
    }

    public void setTreeCode(String treeCode)
    {
        this.treeCode = treeCode;
    }

    public String getTreeParentCode()
    {
        return treeParentCode;
    }

    public void setTreeParentCode(String treeParentCode)
    {
        this.treeParentCode = treeParentCode;
    }

    public String getTreeName()
    {
        return treeName;
    }

    public void setTreeName(String treeName)
    {
        this.treeName = treeName;
    }

    public String getParentMenuId()
    {
        return parentMenuId;
    }

    public void setParentMenuId(String parentMenuId)
    {
        this.parentMenuId = parentMenuId;
    }

    public String getParentMenuName()
    {
        return parentMenuName;
    }

    public void setParentMenuName(String parentMenuName)
    {
        this.parentMenuName = parentMenuName;
    }

    public boolean isSub()
    {
        return isSub(this.tplCategory);
    }

    public static boolean isSub(String tplCategory)
    {
        return tplCategory != null && StringUtils.equals(GenConstants.TPL_SUB, tplCategory);
    }

    public boolean isTree()
    {
        return isTree(this.tplCategory);
    }

    public static boolean isTree(String tplCategory)
    {
        return tplCategory != null && StringUtils.equals(GenConstants.TPL_TREE, tplCategory);
    }

    public boolean isCrud()
    {
        return isCrud(this.tplCategory);
    }

    public static boolean isCrud(String tplCategory)
    {
        return tplCategory != null && StringUtils.equals(GenConstants.TPL_CRUD, tplCategory);
    }

    public boolean isSuperColumn(String javaField)
    {
        return isSuperColumn(this.tplCategory, javaField);
    }

    public static boolean isSuperColumn(String tplCategory, String javaField)
    {
        if (isTree(tplCategory))
        {
            return StringUtils.equalsAnyIgnoreCase(javaField,
                    ArrayUtils.addAll(GenConstants.TREE_ENTITY, GenConstants.BASE_ENTITY));
        }
        return StringUtils.equalsAnyIgnoreCase(javaField, GenConstants.BASE_ENTITY);
    }

    public String getDataName() {
        return dataName;
    }

    public void setDataName(String dataName) {
        this.dataName = dataName;
    }
}