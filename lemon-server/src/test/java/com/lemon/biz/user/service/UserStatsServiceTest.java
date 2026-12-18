package com.lemon.biz.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lemon.biz.favorite.mapper.UserFavoriteMapper;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.practice.mapper.AnswerRecordMapper;
import com.lemon.biz.practice.mapper.AnswerRecordMapper.ModuleStats;
import com.lemon.biz.wrong.mapper.UserWrongQuestionMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UserStatsServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);

    private static LocalDate daysAgo(int n) {
        return TODAY.minusDays(n);
    }

    @Test
    void noRecords() {
        assertThat(UserStatsService.streakDays(List.of(), TODAY)).isZero();
    }

    @Test
    void consecutiveIncludingToday() {
        assertThat(UserStatsService.streakDays(List.of(daysAgo(0), daysAgo(1), daysAgo(2), daysAgo(4)), TODAY)).isEqualTo(3);
    }

    @Test
    void todayNotYetButYesterdayCounts() {
        // 今天还没做题，昨天之前连续 2 天：仍算 2 天，不清零
        assertThat(UserStatsService.streakDays(List.of(daysAgo(1), daysAgo(2)), TODAY)).isEqualTo(2);
    }

    @Test
    void brokenStreak() {
        assertThat(UserStatsService.streakDays(List.of(daysAgo(2), daysAgo(3)), TODAY)).isZero();
    }

    @Test
    void onlyToday() {
        assertThat(UserStatsService.streakDays(List.of(daysAgo(0)), TODAY)).isEqualTo(1);
    }

    // ==================== 按当前小程序的模块统计 ====================

    private final AnswerRecordMapper records = mock(AnswerRecordMapper.class);
    private final UserWrongQuestionMapper wrongs = mock(UserWrongQuestionMapper.class);
    private final UserFavoriteMapper favorites = mock(UserFavoriteMapper.class);
    private final MiniAppService miniApps = mock(MiniAppService.class);
    private final UserStatsService service = new UserStatsService(records, wrongs, favorites, miniApps);

    @Test
    void onlyCountsModulesOfCurrentApp() {
        when(miniApps.moduleFilter()).thenReturn(Set.of(4L));
        ModuleStats m = new ModuleStats();
        m.setTotal(10);
        m.setRightCount(7);
        m.setQuestions(6);
        m.setToday(2);
        when(records.statsInModules(eq(1L), eq(Set.of(4L)), any())).thenReturn(m);
        when(records.selectAnswerDates(anyLong(), anyInt())).thenReturn(List.of(LocalDate.now()));
        when(wrongs.selectCount(any())).thenReturn(1L);
        when(favorites.selectCount(any())).thenReturn(3L);

        UserStatsService.Stats s = service.get(1L);

        assertThat(s.answerTotal()).isEqualTo(10);
        assertThat(s.questionTotal()).isEqualTo(6);
        assertThat(s.accuracy()).isEqualTo(70);
        assertThat(s.todayCount()).isEqualTo(2);
        assertThat(s.streakDays()).isEqualTo(1);
        assertThat(s.wrongCount()).isEqualTo(1);
        assertThat(s.favoriteCount()).isEqualTo(3);
        // 有过滤时不走不分模块的统计
        verify(records, never()).countDistinctQuestions(anyLong());
        verify(records, never()).selectCount(any());
    }

    @Test
    void noModuleRecordsStillKeepsAccountStreak() {
        // 在别的小程序里天天做题、这里的模块一题没做：做题数为 0，连续天数仍按账号算
        when(miniApps.moduleFilter()).thenReturn(Set.of(4L));
        when(records.statsInModules(eq(1L), eq(Set.of(4L)), any())).thenReturn(new ModuleStats());
        when(records.selectAnswerDates(anyLong(), anyInt())).thenReturn(List.of(LocalDate.now(), LocalDate.now().minusDays(1)));

        UserStatsService.Stats s = service.get(1L);

        assertThat(s.answerTotal()).isZero();
        assertThat(s.accuracy()).isZero();
        assertThat(s.streakDays()).isEqualTo(2);
    }

    @Test
    void showsAllModulesUsesAccountWideCounts() {
        when(miniApps.moduleFilter()).thenReturn(null);
        when(records.selectCount(any())).thenReturn(5L);
        when(records.countDistinctQuestions(1L)).thenReturn(4L);

        UserStatsService.Stats s = service.get(1L);

        assertThat(s.answerTotal()).isEqualTo(5);
        assertThat(s.questionTotal()).isEqualTo(4);
        verify(records, never()).statsInModules(anyLong(), any(), any());
    }
}
