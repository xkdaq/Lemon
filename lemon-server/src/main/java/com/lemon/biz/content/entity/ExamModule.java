package com.lemon.biz.content.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.lemon.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 模块（政治 / 教育学）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`module`")
public class ExamModule extends BaseEntity {

    /** 名称 */
    private String name;

    /** 图标 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String icon;

    /** 排序，越小越靠前 */
    private Integer sort;

    /** 1 免费（不需要激活） 0 收费（激活码激活） */
    private Integer free;

    /** 1 小程序内可购买（还要求非免费、有上架套餐） */
    private Integer payEnabled;

    /** 1 仅开通的用户可见：没开通或已到期的用户看不到这个模块（首页、题库、购买都不出现）；只对收费模块生效 */
    private Integer grantOnly;

    /** 单选题 / 判断题每题分值 */
    private java.math.BigDecimal singleScore;

    /** 多选题每题分值 */
    private java.math.BigDecimal multiScore;

    /** 1 上架 0 下架 */
    private Integer status;

    @TableLogic
    @JsonIgnore
    private Integer deleted;
}
