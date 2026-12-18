package com.lemon.biz.release.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.lemon.common.BaseEntity;
import java.time.LocalDateTime;
import java.util.Set;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 发布记录：小程序（含网页端）、管理后台、后端每次提审 / 发布一条。
 * 某个端的「当前线上」= 状态为已发布、发布时间最新的那条。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`app_release`")
public class AppRelease extends BaseEntity {

    /** 小程序或网页端（看 appId） */
    public static final String TARGET_APP = "app";
    public static final String TARGET_ADMIN = "admin";
    public static final String TARGET_SERVER = "server";
    public static final Set<String> TARGETS = Set.of(TARGET_APP, TARGET_ADMIN, TARGET_SERVER);

    public static final int REVIEWING = 1;
    /** 审核通过，还没点发布 */
    public static final int APPROVED = 2;
    public static final int RELEASED = 3;
    public static final int REJECTED = 4;
    /** 撤回审核，或审核通过后不发了 */
    public static final int WITHDRAWN = 5;
    /** 发布后又回退到上一版 */
    public static final int ROLLED_BACK = 6;

    private String target;

    /** mini_app.id（target = app 时） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long appId;

    private String version;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String commitHash;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String content;

    private Integer status;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime submittedAt;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime reviewedAt;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime releasedAt;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;

    private Long adminId;

    @TableLogic
    @JsonIgnore
    private Integer deleted;
}
