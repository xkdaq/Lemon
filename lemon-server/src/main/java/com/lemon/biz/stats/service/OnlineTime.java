package com.lemon.biz.stats.service;

import java.time.LocalDate;

/**
 * 在线时长的估算规则：登录用户两次请求间隔不超过 5 分钟，就把这段间隔算作在线；
 * 超过 5 分钟（切到后台、离开）不算。按后一次请求的日期累计到 user_active_day.online_seconds。
 * 先在 Redis 里按天累计毫秒，{@link OnlineFlushJob} 每 5 分钟写一次库。
 */
public final class OnlineTime {

    /** 两次请求间隔不超过这个就算在线 */
    public static final long MAX_GAP_MS = 5 * 60 * 1000L;

    private OnlineTime() {
    }

    /** 用户上一次请求的时间（毫秒） */
    static String lastKey(Long userId) {
        return "stat:online:last:" + userId;
    }

    /** 某天还没写库的在线毫秒：hash，field = userId */
    public static String pendingKey(LocalDate day) {
        return "stat:online:pending:" + day;
    }

    /** 正在写库的那一份（写库前从 pending 改名过来，写完删掉；写库失败下次接着写） */
    static String flushingKey(LocalDate day) {
        return pendingKey(day) + ":flushing";
    }

    /** 这次请求能算进在线的毫秒数：没有上一次请求、时间倒流、间隔超过 5 分钟都是 0 */
    static long creditMillis(String previous, long now) {
        if (previous == null) {
            return 0;
        }
        long prev;
        try {
            prev = Long.parseLong(previous);
        } catch (NumberFormatException e) {
            return 0;
        }
        long gap = now - prev;
        return gap > 0 && gap <= MAX_GAP_MS ? gap : 0;
    }
}
