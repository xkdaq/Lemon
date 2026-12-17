package com.lemon.biz.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lemon.biz.ai.entity.AiView;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiViewMapper extends BaseMapper<AiView> {

    /** 某用户在 [from, to) 看过 AI 解析的不同题目数，不算 exceptQuestionId（重复看同一题不占限额） */
    @Select("""
            SELECT COUNT(DISTINCT question_id) FROM ai_view
            WHERE user_id = #{userId} AND created_at >= #{from} AND created_at < #{to} AND question_id <> #{exceptQuestionId}
            """)
    long countQuestions(@Param("userId") Long userId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                        @Param("exceptQuestionId") Long exceptQuestionId);

    @Data
    class DayRow {
        private LocalDate d;
        private long views;
        private long users;
        private long cached;
    }

    @Select("""
            SELECT DATE(created_at) AS d, COUNT(*) AS views, COUNT(DISTINCT user_id) AS users, SUM(cached) AS cached
            FROM ai_view WHERE created_at >= #{from} AND created_at < #{to} GROUP BY DATE(created_at)
            """)
    List<DayRow> byDay(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("SELECT COUNT(DISTINCT user_id) FROM ai_view WHERE created_at >= #{from} AND created_at < #{to}")
    long users(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
