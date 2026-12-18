package com.lemon.biz.stats.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OnlineTimeTest {

    @Test
    void creditsGapsUpToFiveMinutes() {
        long now = 1_000_000_000L;
        assertThat(OnlineTime.creditMillis(null, now)).isZero();
        assertThat(OnlineTime.creditMillis("abc", now)).isZero();
        assertThat(OnlineTime.creditMillis(String.valueOf(now - 30_000), now)).isEqualTo(30_000);
        assertThat(OnlineTime.creditMillis(String.valueOf(now - OnlineTime.MAX_GAP_MS), now)).isEqualTo(OnlineTime.MAX_GAP_MS);
        // 超过 5 分钟（离开过）、时间倒流都不算
        assertThat(OnlineTime.creditMillis(String.valueOf(now - OnlineTime.MAX_GAP_MS - 1), now)).isZero();
        assertThat(OnlineTime.creditMillis(String.valueOf(now + 5), now)).isZero();
    }
}
