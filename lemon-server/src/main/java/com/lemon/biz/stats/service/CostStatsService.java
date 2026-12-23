package com.lemon.biz.stats.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.ai.mapper.AiCallLogMapper;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.user.mapper.SmsLogMapper;
import com.lemon.biz.user.sms.SmsLog;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 数据统计 · 成本：AI 解析（DeepSeek 调用记录里估算好的费用）和短信（已提交条数，费用 = 条数 × 系统参数里的单价）。
 * 单价放在前端乘，后台改了单价马上按新单价显示。
 */
@Service
@RequiredArgsConstructor
public class CostStatsService {

    private final AiCallLogMapper aiCallLogMapper;
    private final SmsLogMapper smsLogMapper;
    private final SysConfigService config;

    /**
     * @param aiCost   AI 费用（元）
     * @param aiCalls  调用 DeepSeek 次数（含失败）
     * @param sms      已提交的短信条数（不含失败和开发环境未实际发送的）
     */
    public record CostDay(@JsonFormat(pattern = "yyyy-MM-dd") LocalDate date, BigDecimal aiCost, long aiCalls, long sms) {
    }

    public record CostSum(BigDecimal aiCost, long sms) {
    }

    /**
     * @param smsPrice          短信单价（元 / 条），没填为 null
     * @param smsRemaining      短信剩余条数（系统参数 sms.remaining，每成功发一条减 1），没填为 null
     * @param smsAlertThreshold 剩余降到多少条时飞书告警
     * @param period            近 N 天合计（和 days 同一区间）
     */
    public record CostStats(BigDecimal smsPrice, Long smsRemaining, int smsAlertThreshold,
                            CostSum today, CostSum month, CostSum period, CostSum total, List<CostDay> days) {
    }

    public CostStats stats(int days) {
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(days - 1L);
        LocalDateTime fromTime = from.atStartOfDay();
        Map<LocalDate, AiCallLogMapper.DayRow> ai = aiCallLogMapper.byDay(fromTime, today.plusDays(1).atStartOfDay()).stream()
                .collect(Collectors.toMap(AiCallLogMapper.DayRow::getD, Function.identity()));
        Map<String, SmsLogMapper.DayCount> sms = smsLogMapper.countByDay(fromTime).stream()
                .collect(Collectors.toMap(SmsLogMapper.DayCount::day, Function.identity()));
        List<CostDay> list = new ArrayList<>();
        BigDecimal periodAi = BigDecimal.ZERO;
        long periodSms = 0;
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            AiCallLogMapper.DayRow a = ai.get(d);
            SmsLogMapper.DayCount s = sms.get(d.toString());
            BigDecimal cost = a == null || a.getCost() == null ? BigDecimal.ZERO : a.getCost();
            long count = s == null ? 0 : s.ok();
            list.add(new CostDay(d, cost, a == null ? 0 : a.getCalls(), count));
            periodAi = periodAi.add(cost);
            periodSms += count;
        }
        return new CostStats(smsPrice(), smsRemaining(), config.getInt(SysConfigService.SMS_ALERT_THRESHOLD, 100),
                sum(today.atStartOfDay()), sum(today.withDayOfMonth(1).atStartOfDay()),
                new CostSum(periodAi, periodSms), sum(null), list);
    }

    /** from 起到现在的合计；from 为空表示全部 */
    private CostSum sum(LocalDateTime from) {
        long sms = smsLogMapper.selectCount(Wrappers.<SmsLog>lambdaQuery()
                .eq(SmsLog::getStatus, SmsLog.STATUS_OK)
                .ge(from != null, SmsLog::getCreatedAt, from));
        return new CostSum(aiCallLogMapper.cost(from, null), sms);
    }

    private Long smsRemaining() {
        String v = config.getString(SysConfigService.SMS_REMAINING, "").trim();
        return v.matches("\\d{1,9}") ? Long.valueOf(v) : null;
    }

    private BigDecimal smsPrice() {
        String v = config.getString(SysConfigService.SMS_PRICE, "");
        try {
            return v.isBlank() ? null : new BigDecimal(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
