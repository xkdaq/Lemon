package com.lemon.biz.user.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.lemon.common.BaseEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用户端用户
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`app_user`")
public class AppUser extends BaseEntity {

    /** 用户名，自动分配（lemon + 数字），不可修改，可用于登录 */
    private String username;

    /** 手机号，跨端合并账号的依据 */
    private String phone;

    /** 手机号是否验证过（短信验证码 / 小程序手机号快速验证）：1 是 0 否 */
    @JsonIgnore
    private Integer phoneVerified;

    /** BCrypt 密码 */
    @JsonIgnore
    private String password;

    /** 1 = 后台重置过密码，登录后提示用户修改 */
    private Integer mustChangePassword;

    /** 小程序 openid */
    @JsonIgnore
    private String openid;

    /** 微信 unionid */
    @JsonIgnore
    private String unionid;

    /** 昵称 */
    private String nickname;

    /** 头像 */
    private String avatar;

    /** 1 Web 2 小程序 */
    private Integer registerFrom;

    /** 注册时所在的端（mini_app.id：哪个小程序或网页端）；老系统导入的用户为空 */
    private Long registerAppId;

    /** 最近使用的端（mini_app.id），登录用户请求用户端接口时更新 */
    private Long lastAppId;

    /** 注册时绑定的邀请人（分销用户的 user_id），绑定后不变 */
    private Long inviterId;

    /** 绑定邀请人的时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime invitedAt;

    /** 1 正常 0 禁用 */
    private Integer status;

    /** 最后登录时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastLoginAt;

    /** 是否设置了密码（接口返回用，不入库） */
    @TableField(exist = false)
    private Boolean hasPassword;

    @TableLogic
    @JsonIgnore
    private Integer deleted;
}
