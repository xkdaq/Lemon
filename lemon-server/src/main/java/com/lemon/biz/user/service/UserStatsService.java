package com.lemon.biz.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.collection.CollectionService;
import com.lemon.biz.favorite.entity.UserFavorite;
import com.lemon.biz.favorite.mapper.UserFavoriteMapper;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.practice.entity.AnswerRecord;
import com.lemon.biz.practice.mapper.AnswerRecordMapper;
import com.lemon.biz.practice.mapper.AnswerRecordMapper.ModuleStats;
import com.lemon.biz.wrong.entity.UserWrongQuestion;
import com.lemon.biz.wrong.mapper.UserWrongQuestionMapper;
import com.lemon.common.Status;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * “我的”页统计。当前小程序只显示部分模块时，做题数、正确率、今日作答、错题、收藏都只算这些模块，
 * 和点进去的列表对得上；连续学习天数按账号算，不分小程序。
 */
@Service
@RequiredArgsConstructor
public class UserStatsService {

    /** 连续打卡最多回溯的天数 */
    private static final int MAX_STREAK_LOOKBACK = 400;

    private final AnswerRecordMapper recordMapper;
    private final UserWrongQuestionMapper wrongMapper;
    private final UserFavoriteMapper favoriteMapper;
    private final MiniAppService miniApps;

    /**
     * @param answerTotal   累计作答次数
     * @param questionTotal 做过的不同题目数
     * @param accuracy      正确率（%），按作答次数计
     * @param streakDays    连续打卡天数（今天或昨天有作答才算连续）
     * @param todayCount    今日作答数
     * @param wrongCount    错题集现有题数
     * @param favoriteCount 收藏题数
     */
    public record Stats(long answerTotal, long questionTotal, int accuracy, int streakDays, long todayCount,
                        long wrongCount, long favoriteCount) {
    }

    /** 用户端「我的」页：只算当前小程序显示的模块 */
    public Stats get(Long userId) {
        return get(userId, miniApps.moduleFilter());
    }

    /** 后台用户详情：不分小程序，算全部模块 */
    public Stats getAll(Long userId) {
        return get(userId, null);
    }

    private Stats get(Long userId, Set<Long> filter) {
        LocalDate today = LocalDate.now();
        long total;
        long correct;
        long questions;
        long todayCount;
        if (filter == null) {
            total = recordMapper.selectCount(Wrappers.<AnswerRecord>lambdaQuery().eq(AnswerRecord::getUserId, userId));
            correct = total == 0 ? 0 : recordMapper.selectCount(Wrappers.<AnswerRecord>lambdaQuery()
                    .eq(AnswerRecord::getUserId, userId).eq(AnswerRecord::getIsCorrect, 1));
            questions = total == 0 ? 0 : recordMapper.countDistinctQuestions(userId);
            todayCount = total == 0 ? 0 : recordMapper.selectCount(Wrappers.<AnswerRecord>lambdaQuery()
                    .eq(AnswerRecord::getUserId, userId).ge(AnswerRecord::getCreatedAt, today.atStartOfDay()));
        } else {
            ModuleStats m = recordMapper.statsInModules(userId, filter, today.atStartOfDay());
            total = m == null ? 0 : m.getTotal();
            correct = m == null ? 0 : m.getRightCount();
            questions = m == null ? 0 : m.getQuestions();
            todayCount = m == null ? 0 : m.getToday();
        }
        return new Stats(
                total,
                questions,
                total == 0 ? 0 : (int) Math.round(correct * 100.0 / total),
                streakDays(recordMapper.selectAnswerDates(userId, MAX_STREAK_LOOKBACK), today),
                todayCount,
                wrongMapper.selectCount(Wrappers.<UserWrongQuestion>lambdaQuery()
                        .eq(UserWrongQuestion::getUserId, userId).eq(UserWrongQuestion::getStatus, Status.ON)
                        .in(filter != null, UserWrongQuestion::getModuleId, filter)
                        .inSql(UserWrongQuestion::getQuestionId, CollectionService.EXISTING_QUESTIONS)),
                favoriteMapper.selectCount(Wrappers.<UserFavorite>lambdaQuery().eq(UserFavorite::getUserId, userId)
                        .in(filter != null, UserFavorite::getModuleId, filter)
                        .inSql(UserFavorite::getQuestionId, CollectionService.EXISTING_QUESTIONS)));
    }

    /**
     * 连续打卡天数：从今天（今天没做题则从昨天）往前数连续有作答的天数。
     *
     * @param datesDesc 有作答的日期，倒序且去重
     */
    static int streakDays(List<LocalDate> datesDesc, LocalDate today) {
        if (datesDesc.isEmpty()) {
            return 0;
        }
        LocalDate expected = datesDesc.get(0).equals(today) ? today : today.minusDays(1);
        int streak = 0;
        for (LocalDate d : datesDesc) {
            if (d.equals(expected)) {
                streak++;
                expected = expected.minusDays(1);
            } else if (d.isBefore(expected)) {
                break;
            }
        }
        return streak;
    }
}
