package com.lemon.biz.stats.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.stats.mapper.StatsMapper;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.security.StpAppUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录用户请求用户端接口时：
 * <ul>
 *   <li>记录活跃日：每天第一次请求写一条 user_active_day（Redis 去重，每人每天只写一次库）。用于工作台日活和数据统计里的活跃、留存</li>
 *   <li>记录最近使用的端（app_user.last_app_id）：Redis 里记着上次的端，换了端才写库</li>
 *   <li>估算在线时长：两次请求间隔不超过 5 分钟算在线，先在 Redis 里按天累计，{@link OnlineFlushJob} 定时写库（规则见 {@link OnlineTime}）</li>
 *   <li>登录续期：token 每天第一次请求时把有效期续满 90 天（{@link StpAppUtil#renewIfNeeded()}），在用的人不会到期被踢出去</li>
 * </ul>
 * 失败不影响正常请求。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ActivityTracker implements HandlerInterceptor {

    private static final Duration LAST_APP_TTL = Duration.ofDays(7);
    /** 上一次请求时间的保存时长：比 5 分钟长一点就够 */
    private static final Duration LAST_SEEN_TTL = Duration.ofMinutes(10);
    /** 没写库的在线时长最多留 3 天（写库任务长时间不跑时兜底清理） */
    private static final Duration PENDING_TTL = Duration.ofDays(3);

    private final StringRedisTemplate redis;
    private final StatsMapper mapper;
    private final AppUserMapper userMapper;
    private final MiniAppService miniApps;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        try {
            Long userId = StpAppUtil.userIdOrNull();
            if (userId != null) {
                LocalDate today = LocalDate.now();
                Boolean first = redis.opsForValue().setIfAbsent("stat:act:" + today + ":" + userId, "1", Duration.ofDays(2));
                if (Boolean.TRUE.equals(first)) {
                    mapper.markActive(userId, today);
                }
                trackApp(userId);
                trackOnline(userId, today);
                StpAppUtil.renewIfNeeded();
            }
        } catch (Exception e) {
            log.warn("记录活跃失败: {}", e.getMessage());
        }
        return true;
    }

    private void trackOnline(Long userId, LocalDate today) {
        long now = System.currentTimeMillis();
        String key = OnlineTime.lastKey(userId);
        String previous = redis.opsForValue().get(key);
        redis.opsForValue().set(key, String.valueOf(now), LAST_SEEN_TTL);
        long credit = OnlineTime.creditMillis(previous, now);
        if (credit > 0) {
            String pending = OnlineTime.pendingKey(today);
            redis.opsForHash().increment(pending, String.valueOf(userId), credit);
            redis.expire(pending, PENDING_TTL);
        }
    }

    private void trackApp(Long userId) {
        MiniApp app = miniApps.current();
        if (app == null || app.getId() == null) {
            return;
        }
        String key = "stat:lastapp:" + userId;
        String id = String.valueOf(app.getId());
        if (id.equals(redis.opsForValue().get(key))) {
            return;
        }
        userMapper.update(null, Wrappers.<AppUser>lambdaUpdate().set(AppUser::getLastAppId, app.getId()).eq(AppUser::getId, userId));
        redis.opsForValue().set(key, id, LAST_APP_TTL);
    }
}
