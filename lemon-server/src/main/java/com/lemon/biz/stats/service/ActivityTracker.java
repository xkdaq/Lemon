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
 * </ul>
 * 失败不影响正常请求。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ActivityTracker implements HandlerInterceptor {

    private static final Duration LAST_APP_TTL = Duration.ofDays(7);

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
            }
        } catch (Exception e) {
            log.warn("记录活跃失败: {}", e.getMessage());
        }
        return true;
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
