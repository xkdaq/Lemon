package com.lemon.biz.user.login;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lemon.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 用户登录记录：每次登录成功一条 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`app_login_log`")
public class AppLoginLog extends BaseEntity {

    public static final int METHOD_PASSWORD = 1;
    public static final int METHOD_REGISTER = 2;
    public static final int METHOD_RESET = 3;
    public static final int METHOD_WX_SILENT = 4;
    public static final int METHOD_WX_PHONE = 5;
    public static final int METHOD_WX_REGISTER = 6;

    private Long userId;

    /** 登录时所在的端（mini_app.id） */
    private Long appId;

    /** 登录方式，见 METHOD_* */
    private Integer method;

    private String ip;

    /** ios / android / windows / mac / devtools 等 */
    private String platform;

    /** 系统和版本，如 iOS 17.2 */
    private String os;

    /** 机型 */
    private String device;

    /** 微信版本或浏览器，如 微信 8.0.47、Chrome 120 */
    private String client;

    private String userAgent;

    public static String methodText(Integer m) {
        if (m == null) {
            return "";
        }
        return switch (m) {
            case METHOD_PASSWORD -> "密码登录";
            case METHOD_REGISTER -> "手机号注册";
            case METHOD_RESET -> "找回密码";
            case METHOD_WX_SILENT -> "微信自动登录";
            case METHOD_WX_PHONE -> "微信手机号登录";
            case METHOD_WX_REGISTER -> "微信手机号注册";
            default -> "其他";
        };
    }
}
