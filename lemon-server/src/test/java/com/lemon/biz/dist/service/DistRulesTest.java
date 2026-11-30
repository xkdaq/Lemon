package com.lemon.biz.dist.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.lemon.biz.dist.entity.Commission;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** 分成计算、退款扣回 */
class DistRulesTest {

    @Test
    void commissionRoundsDownToFen() {
        // 19.9 元 × 30% = 5.97 元
        assertThat(DistService.commissionOf(1990, new BigDecimal("30"))).isEqualTo(597);
        // 1.9 元 × 33.33% = 0.633... → 0.63
        assertThat(DistService.commissionOf(190, new BigDecimal("33.33"))).isEqualTo(63);
        // 5.9 元 × 12.5% = 0.7375 → 0.73
        assertThat(DistService.commissionOf(590, new BigDecimal("12.5"))).isEqualTo(73);
        assertThat(DistService.commissionOf(1990, new BigDecimal("100"))).isEqualTo(1990);
        assertThat(DistService.commissionOf(1, new BigDecimal("50"))).isZero();
        assertThat(DistService.commissionOf(0, new BigDecimal("30"))).isZero();
        assertThat(DistService.commissionOf(1990, BigDecimal.ZERO)).isZero();
        assertThat(DistService.commissionOf(1990, null)).isZero();
    }

    @Test
    void fullRefundReversesEverything() {
        Commission c = commission(1990, "33.33", 663);
        assertThat(DistService.reversedOf(c, 1990, 1990)).isEqualTo(663);
        // 多次部分退款累计到全额
        assertThat(DistService.reversedOf(c, 2000, 1990)).isEqualTo(663);
    }

    @Test
    void partialRefundReversesProportionally() {
        Commission c = commission(1990, "30", 597);
        // 退 5 元：扣回 1.5 元
        assertThat(DistService.reversedOf(c, 500, 1990)).isEqualTo(150);
        // 累计退 10 元：扣回 3 元
        assertThat(DistService.reversedOf(c, 1000, 1990)).isEqualTo(300);
        // 累计退 19.89：按比例 596.7 → 596，没超过分成
        assertThat(DistService.reversedOf(c, 1989, 1990)).isEqualTo(596);
    }

    @Test
    void formatting() {
        assertThat(DistService.maskPhone("13812345678")).isEqualTo("138****5678");
        assertThat(DistService.maskPhone(null)).isNull();
        assertThat(DistService.yuan(597)).isEqualTo("5.97");
        assertThat(DistService.yuan(1000)).isEqualTo("10");
        assertThat(DistService.normalizeCode(" ab12cd ")).isEqualTo("AB12CD");
    }

    private static Commission commission(int paid, String ratio, int amount) {
        Commission c = new Commission();
        c.setOrderAmount(paid);
        c.setRatio(new BigDecimal(ratio));
        c.setAmount(amount);
        c.setReversedAmount(0);
        return c;
    }
}
