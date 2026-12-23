package com.lemon.biz.user.sms;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.notify.FeishuNotifier;
import com.lemon.biz.operation.mapper.SysConfigMapper;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.user.mapper.SmsLogMapper;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 短信剩余条数：系统参数 sms.remaining 由管理员按 Spug 账户余量填写，每成功提交一条减 1（减到 0 为止）；
 * 降到告警阈值 sms.alert_threshold、以及用完（0）时各推一次飞书。留空表示不统计。
 * <p>
 * 只是按我们自己发出去的条数估算，和 Spug 实际余量可能有出入，充值或对账后在后台改成实际剩余量。
 */
@Service
@RequiredArgsConstructor
public class SmsQuotaService {

    private static final int AVG_DAYS = 7;

    private final SysConfigMapper configMapper;
    private final SysConfigService configService;
    private final SmsLogMapper logMapper;
    private final FeishuNotifier notifier;

    /**
     * 成功提交一条短信后调用。行锁保证并发发送时每条都扣到、阈值只会被一条命中。
     *
     * @return 扣减后的剩余条数；没在统计（参数为空）时返回 null
     */
    @Transactional(rollbackFor = Exception.class)
    public Long consume() {
        String v = configMapper.selectValueForUpdate(SysConfigService.SMS_REMAINING);
        if (v == null || !v.trim().matches("\\d{1,9}")) {
            return null;
        }
        long before = Long.parseLong(v.trim());
        if (before <= 0) {
            return 0L;
        }
        long after = before - 1;
        configMapper.updateValue(SysConfigService.SMS_REMAINING, String.valueOf(after));
        alertIfNeeded(after);
        return after;
    }

    private void alertIfNeeded(long left) {
        int threshold = configService.getInt(SysConfigService.SMS_ALERT_THRESHOLD, 100);
        if (left != 0 && (threshold <= 0 || left != threshold)) {
            return;
        }
        long recent = logMapper.selectCount(Wrappers.<SmsLog>lambdaQuery()
                .eq(SmsLog::getStatus, SmsLog.STATUS_OK)
                .ge(SmsLog::getCreatedAt, LocalDateTime.now().minusDays(AVG_DAYS)));
        double perDay = recent / (double) AVG_DAYS;
        String usage = String.format("**近 %d 天**：发了 %d 条，平均每天 %.1f 条", AVG_DAYS, recent, perDay);
        String howTo = "请到 Spug 控制台充值，充值后在后台「系统 → 系统参数」把 sms.remaining 改成新的剩余条数。";
        if (left == 0) {
            notifier.send(FeishuNotifier.Level.DANGER, "短信余量已用完",
                    "按后台记的剩余条数算，短信已经用完，用户可能收不到注册 / 找回密码的验证码。\n"
                            + usage + "\n" + howTo);
        } else {
            String days = perDay > 0 ? String.format("，照这个速度大约还能用 %d 天", (long) (left / perDay)) : "";
            notifier.send(FeishuNotifier.Level.WARN, "短信余量不足：剩 " + left + " 条",
                    "**剩余**：" + left + " 条（告警阈值 " + threshold + " 条）" + days + "\n"
                            + usage + "\n" + howTo);
        }
    }
}
