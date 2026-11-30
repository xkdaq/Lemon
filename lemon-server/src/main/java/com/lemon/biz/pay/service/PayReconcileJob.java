package com.lemon.biz.pay.service;

import com.lemon.biz.pay.wx.XpayClient;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每 5 分钟对账：待支付单查单补发货 / 超时关闭，退款中的单查退款结果。推送丢了也能兜住。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PayReconcileJob {

    private final PayOrderService orderService;
    private final RefundService refundService;
    private final XpayClient xpay;
    private final StringRedisTemplate redis;

    @Scheduled(fixedDelay = 5 * 60 * 1000, initialDelay = 60 * 1000)
    public void run() {
        // 多实例只跑一个
        Boolean first = redis.opsForValue().setIfAbsent("pay:reconcile", "1", Duration.ofMinutes(4));
        if (!Boolean.TRUE.equals(first) || !xpay.configured()) {
            return;
        }
        try {
            orderService.reconcilePending();
            refundService.syncRefunding();
        } catch (Exception e) {
            log.warn("支付对账失败", e);
        }
    }
}
