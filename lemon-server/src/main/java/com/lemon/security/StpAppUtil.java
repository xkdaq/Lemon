package com.lemon.security;

import cn.dev33.satoken.stp.StpLogic;

/**
 * 用户端（Web / 小程序）登录体系。loginId = app_user.id
 */
public final class StpAppUtil {

    public static final String TYPE = "app";
    public static final StpLogic LOGIC = new StpLogic(TYPE);
    /**
     * 登录有效期 90 天（秒），每天第一次请求时续满：常用的人不会被踢出去重新输密码。
     * 只管用户端；管理后台用 application.yml 里的 sa-token.timeout（30 天）
     */
    public static final long TIMEOUT = 90L * 24 * 3600;
    /** 剩余有效期比 TIMEOUT 少了这么多才续期，也就是每个 token 每天最多续一次 */
    private static final long RENEW_AFTER = 24L * 3600;

    private StpAppUtil() {
    }

    public static void login(Long userId) {
        LOGIC.login(userId, TIMEOUT);
    }

    /** 当前请求的 token 剩余有效期不满 TIMEOUT 减一天时续满（老的 30 天 token 也会被续成 90 天） */
    public static void renewIfNeeded() {
        long left = LOGIC.getTokenTimeout();
        if (left >= 0 && TIMEOUT - left > RENEW_AFTER) {
            LOGIC.renewTimeout(TIMEOUT);
        }
    }

    public static String token() {
        return LOGIC.getTokenValue();
    }

    public static void checkLogin() {
        LOGIC.checkLogin();
    }

    public static boolean isLogin() {
        return LOGIC.isLogin();
    }

    public static Long userId() {
        return LOGIC.getLoginIdAsLong();
    }

    /** 未登录返回 null，用于允许匿名访问但登录后返回个性化数据（进度等）的接口 */
    public static Long userIdOrNull() {
        return LOGIC.isLogin() ? LOGIC.getLoginIdAsLong() : null;
    }

    public static void logout() {
        LOGIC.logout();
    }
}
