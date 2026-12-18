package com.lemon.biz.pay.service;

import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每分钟对账：待支付单查单补发货 / 超过 10 分钟没付的关闭，退款中的单查退款结果。推送丢了也能兜住。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PayReconcileJob {

    private final PayOrderService orderService;
    private final RefundService refundService;
    private final StringRedisTemplate redis;

    @Scheduled(fixedDelay = 60 * 1000, initialDelay = 60 * 1000)
    public void run() {
        // 多实例只跑一个
        Boolean first = redis.opsForValue().setIfAbsent("pay:reconcile", "1", Duration.ofSeconds(50));
        // 每个订单按自己的小程序查单；没配虚拟支付的小程序查单会失败并跳过
        if (!Boolean.TRUE.equals(first)) {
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
