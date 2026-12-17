package com.lemon.biz.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lemon.biz.ai.entity.AiCallLog;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiCallLogMapper extends BaseMapper<AiCallLog> {

    @Data
    class DayRow {
        private LocalDate d;
        /** 调用次数（含失败） */
        private long calls;
        private long failed;
        /** 管理员重新生成的次数 */
        private long adminCalls;
        private long hitTokens;
        private long missTokens;
        private long outputTokens;
        private BigDecimal cost;
    }

    @Select("""
            SELECT DATE(created_at) AS d, COUNT(*) AS calls, SUM(success = 0) AS failed, SUM(admin_id IS NOT NULL) AS admin_calls,
                   SUM(prompt_hit_tokens) AS hit_tokens, SUM(prompt_miss_tokens) AS miss_tokens,
                   SUM(completion_tokens) AS output_tokens, SUM(cost) AS cost
            FROM ai_call_log WHERE created_at >= #{from} AND created_at < #{to} GROUP BY DATE(created_at)
            """)
    List<DayRow> byDay(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** [from, to) 的费用；to 为空表示到现在 */
    @Select("""
            <script>
            SELECT IFNULL(SUM(cost), 0) FROM ai_call_log WHERE 1 = 1
            <if test="from != null"> AND created_at &gt;= #{from}</if>
            <if test="to != null"> AND created_at &lt; #{to}</if>
            </script>
            """)
    BigDecimal cost(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
