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
}
