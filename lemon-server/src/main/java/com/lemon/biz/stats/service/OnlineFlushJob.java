package com.lemon.biz.stats.service;

import com.lemon.biz.stats.mapper.StatsMapper;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每 5 分钟把 Redis 里累计的在线时长写进 user_active_day（昨天、今天两份） */
@Slf4j
@Component
@RequiredArgsConstructor
public class OnlineFlushJob {

    private static final String LOCK = "stat:online:flush:lock";

    private final StringRedisTemplate redis;
    private final StatsMapper mapper;

    @Scheduled(fixedDelay = 5 * 60 * 1000, initialDelay = 60 * 1000)
    public void flush() {
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(LOCK, "1", Duration.ofMinutes(4)))) {
            return;
        }
        try {
            LocalDate today = LocalDate.now();
            flush(today.minusDays(1));
            flush(today);
        } catch (Exception e) {
            log.warn("写在线时长失败: {}", e.getMessage());
        } finally {
            redis.delete(LOCK);
        }
    }

    private void flush(LocalDate day) {
        String flushing = OnlineTime.flushingKey(day);
        // 上次写库失败留下的先写；没有的话把 pending 改名过来（改名之后新的请求累计到新的 pending 里）
        if (!Boolean.TRUE.equals(redis.hasKey(flushing))) {
            String pending = OnlineTime.pendingKey(day);
            if (!Boolean.TRUE.equals(redis.hasKey(pending))) {
                return;
            }
            redis.rename(pending, flushing);
        }
        Map<Object, Object> entries = redis.opsForHash().entries(flushing);
        List<StatsMapper.OnlineAdd> rows = new ArrayList<>();
        for (Map.Entry<Object, Object> e : entries.entrySet()) {
            try {
                long seconds = Long.parseLong(e.getValue().toString()) / 1000;
                if (seconds > 0) {
                    rows.add(new StatsMapper.OnlineAdd(Long.parseLong(e.getKey().toString()), (int) Math.min(seconds, 86400)));
                }
            } catch (NumberFormatException ignored) {
                // 脏数据跳过
            }
        }
        for (int i = 0; i < rows.size(); i += 500) {
            mapper.addOnline(day, rows.subList(i, Math.min(i + 500, rows.size())));
        }
        redis.delete(flushing);
    }
}
