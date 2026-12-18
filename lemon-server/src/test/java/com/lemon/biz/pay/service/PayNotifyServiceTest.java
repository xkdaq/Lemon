package com.lemon.biz.pay.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.lemon.biz.access.service.ActivationService;
import com.lemon.biz.dist.entity.Commission;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.user.entity.AppUser;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** 付款通知的卡片内容 */
class PayNotifyServiceTest {

    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 12, 1, 11, 53, 2);

    @Test
    void invitedBuyerShowsCommission() {
        PayOrder o = order(0, "android", PayOrder.CHANNEL_WXPAY);
        AppUser buyer = user(401L, "考生9406", "17600009406", 2L);
        AppUser inviter = user(2L, "考生7328", "13800007328", null);
        Commission c = new Commission();
        c.setDistributorUserId(2L);
        c.setAmount(114);
        c.setRatio(new BigDecimal("60.00"));
        var g = new ActivationService.Granted(null, LocalDateTime.of(2027, 1, 1, 0, 0));

        assertThat(PayNotifyService.title(o)).isEqualTo("新订单：27考研政治 1.90 元");
        String s = PayNotifyService.content(o, buyer, g, c, inviter, new PayNotifyService.Today(2, 380));
        assertThat(s).contains("**实付**：1.90 元（微信支付 · 安卓）")
                .contains("**用户**：考生9406（176****9406，ID 401）")
                .contains("**有效期**：开通到 2027-01-01 00:00")
                .contains("**分销**：邀请人 考生7328（138****7328，ID 2），分成 1.14 元（60%）")
                .contains("**订单号**：LM261201115253183332")
                .contains("**今日**：第 2 单，合计 3.80 元")
                .doesNotContain("**小程序**");
    }

    @Test
    void showsMiniApp() {
        PayOrder o = order(0, "android", PayOrder.CHANNEL_WXPAY);
        AppUser buyer = user(401L, "考生9406", "17600009406", null);
        var g = new ActivationService.Granted(null, LocalDateTime.of(2027, 1, 1, 0, 0));

        assertThat(PayNotifyService.title(o, "柠檬教招")).isEqualTo("新订单：27考研政治 1.90 元 · 柠檬教招");
        assertThat(PayNotifyService.title(o, null)).isEqualTo("新订单：27考研政治 1.90 元");
        String s = PayNotifyService.content(o, buyer, g, null, null, new PayNotifyService.Today(1, 190), "柠檬教招");
        assertThat(s).startsWith("**小程序**：柠檬教招\n**套餐**：");
    }

    @Test
    void renewalWithoutInviter() {
        PayOrder o = order(0, "ios", PayOrder.CHANNEL_APPLE);
        AppUser buyer = user(5L, null, null, null);
        buyer.setUsername("lemon");
        var g = new ActivationService.Granted(LocalDateTime.of(2026, 12, 20, 0, 0), LocalDateTime.of(2027, 1, 1, 0, 0));

        String s = PayNotifyService.content(o, buyer, g, null, null, new PayNotifyService.Today(1, 190));
        assertThat(s).contains("（苹果支付 · iPhone）")
                .contains("**用户**：lemon（ID 5）")
                .contains("**有效期**：续费 2026-12-20 00:00 → 2027-01-01 00:00")
                .doesNotContain("分销");
    }

    @Test
    void notExtendedAndSandbox() {
        PayOrder o = order(1, null, null);
        var g = new ActivationService.Granted(LocalDateTime.of(2030, 11, 30, 23, 59, 59), LocalDateTime.of(2030, 11, 30, 23, 59, 59));
        AppUser buyer = user(337L, "审核测试", null, 2L);

        assertThat(PayNotifyService.title(o)).startsWith("【沙箱】新订单");
        String s = PayNotifyService.content(o, buyer, g, null, null, new PayNotifyService.Today(1, 190));
        assertThat(s).contains("（未知渠道 · 未知设备）")
                .contains("已晚于套餐，**没有延长**")
                .contains("有邀请人（ID 2），但没有分成");
    }

    private static PayOrder order(int env, String platform, Integer channel) {
        PayOrder o = new PayOrder();
        o.setOrderNo("LM261201115253183332");
        o.setUserId(401L);
        o.setPlanName("27考研政治");
        o.setAmount(190);
        o.setPaidAmount(190);
        o.setPaidAt(PAID_AT);
        o.setEnv(env);
        o.setPlatform(platform);
        o.setPayChannel(channel);
        return o;
    }

    private static AppUser user(Long id, String nickname, String phone, Long inviterId) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setNickname(nickname);
        u.setPhone(phone);
        u.setInviterId(inviterId);
        return u;
    }
}
