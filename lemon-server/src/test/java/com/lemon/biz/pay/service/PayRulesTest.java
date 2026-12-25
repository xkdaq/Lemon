package com.lemon.biz.pay.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.lemon.biz.access.service.ActivationService;
import com.lemon.biz.pay.entity.PayOrder;
import java.time.Duration;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** 开通 / 收回时长的规则 */
class PayRulesTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0, 0);
    private static final LocalDateTime DATE_END = LocalDateTime.of(2027, 12, 31, 23, 59, 59);

    @Test
    void daysFromNowWhenNotActive() {
        assertThat(ActivationService.extendExpire(null, NOW, 1, 30, null)).isEqualTo(NOW.plusDays(30));
        assertThat(ActivationService.extendExpire(NOW.minusDays(1), NOW, 1, 30, null)).isEqualTo(NOW.plusDays(30));
    }

    @Test
    void daysExtendWhenActive() {
        LocalDateTime current = NOW.plusDays(10);
        assertThat(ActivationService.extendExpire(current, NOW, 1, 30, null)).isEqualTo(current.plusDays(30));
    }

    @Test
    void dateTakesLater() {
        assertThat(ActivationService.extendExpire(null, NOW, 2, null, DATE_END)).isEqualTo(DATE_END);
        assertThat(ActivationService.extendExpire(NOW.plusDays(5), NOW, 2, null, DATE_END)).isEqualTo(DATE_END);
        LocalDateTime later = DATE_END.plusDays(1);
        assertThat(ActivationService.extendExpire(later, NOW, 2, null, DATE_END)).isEqualTo(later);
    }

    @Test
    void grantedDurationFromPaidAtWhenNotActiveBefore() {
        PayOrder o = order(null, NOW, NOW.plusDays(30));
        assertThat(RefundService.grantedDuration(o)).isEqualTo(Duration.ofDays(30));
        // 开通前已过期：从支付时间算
        o = order(NOW.minusDays(3), NOW, NOW.plusDays(30));
        assertThat(RefundService.grantedDuration(o)).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void grantedDurationFromBeforeExpireWhenRenewed() {
        PayOrder o = order(NOW.plusDays(10), NOW, NOW.plusDays(40));
        assertThat(RefundService.grantedDuration(o)).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void grantedDurationZeroWhenNothingGranted() {
        assertThat(RefundService.grantedDuration(order(DATE_END, NOW, DATE_END))).isZero();
        assertThat(RefundService.grantedDuration(order(null, NOW, null))).isZero();
    }

    @Test
    void remainingAndYuan() {
        PayOrder o = order(null, NOW, NOW.plusDays(1));
        o.setAmount(1990);
        o.setPaidAmount(1990);
        o.setRefundAmount(500);
        assertThat(RefundService.remaining(o)).isEqualTo(1490);
        assertThat(RefundService.yuan(1990)).isEqualTo("19.9");
        assertThat(RefundService.yuan(100)).isEqualTo("1");
        assertThat(RefundService.yuan(5)).isEqualTo("0.05");
    }

    @Test
    void datePlanNeedsSevenMoreDaysWhenActive() {
        LocalDateTime giftEnd = LocalDateTime.of(2027, 1, 1, 0, 0, 0);
        // 套餐「至 2027-01-01」= 2027-01-01 0 点到期，和注册赠送同一时刻：白买，不能买
        assertThat(ModulePlanService.unavailableReason(2, giftEnd, NOW, giftEnd)).contains("已晚于");
        // 只多一天，不能买
        assertThat(ModulePlanService.unavailableReason(2, giftEnd, NOW, giftEnd.plusDays(1))).contains("不到 7 天");
        // 能多 7 天以上：可以买
        assertThat(ModulePlanService.unavailableReason(2, NOW.plusDays(3), NOW, NOW.plusDays(30))).isNull();
        // 恰好 7 天：可以买；差一秒：不能买
        assertThat(ModulePlanService.unavailableReason(2, NOW.plusDays(3), NOW, NOW.plusDays(10))).isNull();
        assertThat(ModulePlanService.unavailableReason(2, NOW.plusDays(3), NOW, NOW.plusDays(10).minusSeconds(1))).isNotNull();
    }

    @Test
    void plansAlwaysBuyableWhenNotActiveOrDaysPlan() {
        LocalDateTime planEnd = NOW.plusDays(2);
        // 没开通 / 已过期：到某日套餐即使只剩两天也能买
        assertThat(ModulePlanService.unavailableReason(2, null, NOW, planEnd)).isNull();
        assertThat(ModulePlanService.unavailableReason(2, NOW.minusDays(1), NOW, planEnd)).isNull();
        // N 天套餐：买多少加多少，总能买（包括 1 天的测试套餐）
        assertThat(ModulePlanService.unavailableReason(1, NOW.plusDays(100), NOW, NOW.plusDays(101))).isNull();
    }

    @Test
    void orderNoFormat() {
        String no = PayOrderService.newNo("LM");
        assertThat(no).hasSize(20).startsWith("LM").matches("^[A-Z]{2}[0-9]{18}$");
    }

    private static PayOrder order(LocalDateTime before, LocalDateTime paidAt, LocalDateTime after) {
        PayOrder o = new PayOrder();
        o.setAccessBefore(before);
        o.setPaidAt(paidAt);
        o.setAccessAfter(after);
        return o;
    }

    @Test
    void closeReasonFromPayError() {
        assertThat(AppOrderService.closeReason(null)).isEqualTo("用户取消支付");
        assertThat(AppOrderService.closeReason(-2)).isEqualTo("用户取消支付");
        assertThat(AppOrderService.closeReason(-15001)).isEqualTo("支付失败（-15001）");
    }

    @Test
    void failMsgKeepsWechatErrorText() {
        assertThat(AppOrderService.failMsg(4, " App Store top-up unsuccessful ")).isEqualTo("App Store top-up unsuccessful");
        // 用户取消的、没有内容的不记
        assertThat(AppOrderService.failMsg(null, "requestVirtualPayment:fail cancel")).isNull();
        assertThat(AppOrderService.failMsg(-2, "requestVirtualPayment:fail cancel")).isNull();
        assertThat(AppOrderService.failMsg(4, null)).isNull();
        assertThat(AppOrderService.failMsg(4, "  ")).isNull();
        // 超过字段长度的截断，不能因为报错太长关不了单
        assertThat(AppOrderService.failMsg(4, "x".repeat(300))).hasSize(255);
    }

    @Test
    void pendingTimeoutIsTenMinutes() {
        assertThat(PayOrderService.PENDING_TIMEOUT_MINUTES).isEqualTo(10);
    }
}
