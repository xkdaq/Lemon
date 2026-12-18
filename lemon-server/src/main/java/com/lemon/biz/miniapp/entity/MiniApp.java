package com.lemon.biz.miniapp.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lemon.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 一个「端」：微信小程序（各自的登录、虚拟支付、消息推送配置）或网页端（只有一条）。
 * 每个端可以设置显示哪些模块。密钥字段不直接返回给管理端，见 MiniAppAdminService。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`mini_app`")
public class MiniApp extends BaseEntity {

    public static final int TYPE_MINI = 1;
    public static final int TYPE_WEB = 2;

    private String name;

    /** 用户端显示的名称（首页、海报、协议里的 {{名称}}）；空 = 默认品牌名 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String brandName;

    /** 首页标语；空 = 系统参数 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String slogan;

    /** 分享标题；空 = 系统参数 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String shareTitle;

    /** 主题配色；空 = 系统参数 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String theme;

    /** 客服微信号；空 = 系统参数 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String serviceWechat;

    /** 客服说明；空 = 系统参数 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String serviceNote;

    /** 1 微信小程序 2 网页端 */
    private Integer type;

    private String appid;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String secret;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String xpayOfferId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String xpayAppKey;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String xpaySandboxAppKey;

    /** 虚拟支付环境：0 现网 1 沙箱 */
    private Integer xpayEnv;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String msgToken;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String msgAesKey;

    /** 1 显示全部上架模块 0 只显示勾选的模块 */
    private Integer allModules;

    /** 小程序显示购买入口 / 激活码入口 / 恢复老系统错题入口（1 显示 0 隐藏；网页端不用） */
    private Integer mpPay;

    private Integer mpActivation;

    private Integer mpRestore;

    /** 小程序显示 AI 解析（1 显示 0 隐藏；还要填了 Key、题库开了才显示；网页端不用） */
    private Integer mpAi;

    /** 小程序底部显示「背诵」标签页（1 显示 0 隐藏；还要这个端有能看的背诵资料；网页端不用） */
    private Integer mpRecite;

    private Integer sort;

    public boolean isMini() {
        return type != null && type == TYPE_MINI;
    }

    public boolean showsAllModules() {
        return allModules == null || allModules == 1;
    }

    /** 去掉首尾空格后的值，null 当空串 */
    public static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
