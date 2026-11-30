package com.lemon.biz.pay.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.lemon.common.BaseEntity;
import java.time.LocalDate;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 模块套餐：一个价格 + 一个有效期，对应微信后台「道具管理」里的一个道具（价格必须一致）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`module_plan`")
public class ModulePlan extends BaseEntity {

    public static final int TYPE_DAYS = 1;
    public static final int TYPE_DATE = 2;

    private Long moduleId;

    private String name;

    /** 价格（分） */
    private Integer price;

    /** 1 购买后有效 N 天 2 到固定日期为止 */
    private Integer validityType;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer validDays;

    /** 到这一天 23:59:59 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate expireDate;

    private String wxProductId;

    /** 1 上架 0 下架 */
    private Integer status;

    private Integer sort;

    @TableLogic
    @JsonIgnore
    private Integer deleted;
}
