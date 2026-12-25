package com.lemon.biz.pay.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.access.service.ActivationService;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.dist.entity.Commission;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.notify.FeishuNotifier;
import com.lemon.biz.pay.entity.ModulePlan;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.pay.wx.WxMsg;
import com.lemon.biz.pay.wx.XpayClient;
import com.lemon.biz.user.wx.WxMiniClient;
import com.lemon.common.BizException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 订单：下单（生成调起支付参数）、发货（开通模块）、查单、关单。
 * <p>
 * 发货以微信「道具发货推送」为准（前端 success 回调不可信），再用 query_order 兜底（用户支付后前端轮询、每 5 分钟对账）。
 * 推送和查单都走 {@link #fulfill}：锁订单、幂等，重复推送只开通一次。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayOrderService {

    /** 每人每小时最多下多少个待支付单 */
    private static final int PENDING_PER_HOUR = 10;
    private static final DateTimeFormatter NO_TIME = DateTimeFormatter.ofPattern("yyMMddHHmmss");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final PayOrderMapper orderMapper;
    private final ExamModuleMapper moduleMapper;
    private final ModulePlanService planService;
    private final ActivationService activationService;
    private final XpayClient xpay;
    private final WxMiniClient wxMiniClient;
    private final MiniAppService miniApps;
    private final FeishuNotifier notifier;
    private final StringRedisTemplate redis;
    private final TransactionTemplate tx;
    private final com.lemon.biz.dist.service.DistService distService;
    private final PayNotifyService payNotifyService;

    public record CreateResp(String orderNo, XpayClient.PayParams payParams) {
    }

    /** 支付信息：来自发货推送或查单 */
    public record PaidInfo(Integer env, String productId, Integer paidAmount, LocalDateTime paidAt,
                           String wxOrderNo, String transactionId, Integer channel) {
    }

    public enum FulfillResult { FULFILLED, ALREADY, UNKNOWN_ORDER, REJECTED }

    // ==================== 下单 ====================

    /**
     * 下单：wxCode 是前端刚调 wx.login 拿到的 code，用来换 openid 和最新的 session_key（用户态签名必须用有效的 session_key）。
     * 用发起请求的小程序的虚拟支付配置，订单记下 AppID，以后查单、退款都用它。
     */
    public CreateResp create(Long userId, Long planId, String wxCode, String platform) {
        MiniApp app = miniApps.wxApp();
        BizException.throwIf(!xpay.configured(app), "购买功能暂未开通");
        ModulePlan plan = planService.checkBuyable(planId, userId);
        long recent = orderMapper.selectCount(Wrappers.<PayOrder>lambdaQuery().eq(PayOrder::getUserId, userId)
                .eq(PayOrder::getStatus, PayOrder.PENDING).ge(PayOrder::getCreatedAt, LocalDateTime.now().minusHours(1)));
        BizException.throwIf(recent >= PENDING_PER_HOUR, "下单太频繁，请稍后再试");
        WxMiniClient.Session session = wxMiniClient.code2Session(app, wxCode);

        PayOrder o = new PayOrder();
        o.setOrderNo(newNo("LM"));
        o.setUserId(userId);
        o.setOpenid(session.openid());
        o.setAppid(MiniApp.trim(app.getAppid()).isEmpty() ? null : app.getAppid().trim());
        o.setModuleId(plan.getModuleId());
        o.setPlanId(plan.getId());
        o.setPlanName(plan.getName());
        o.setWxProductId(plan.getWxProductId());
        o.setAmount(plan.getPrice());
        o.setValidityType(plan.getValidityType());
        o.setValidDays(plan.getValidDays());
        o.setExpireDate(plan.getExpireDate());
        o.setPlatform(normalizePlatform(platform));
        o.setEnv(xpay.env(app));
        o.setStatus(PayOrder.PENDING);
        o.setRefundAmount(0);
        orderMapper.insert(o);
        XpayClient.PayParams params = xpay.payParams(app, o.getWxProductId(), o.getAmount(), o.getOrderNo(),
                String.valueOf(o.getId()), session.sessionKey(), o.getEnv());
        return new CreateResp(o.getOrderNo(), params);
    }

    /** 业务单号：前缀 + yyMMddHHmmss + 6 位随机数（20 位，满足微信 8~32 位、不以下划线开头） */
    public static String newNo(String prefix) {
        return prefix + LocalDateTime.now(ZONE).format(NO_TIME) + String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private static String normalizePlatform(String p) {
        if (p == null || p.isBlank()) {
            return null;
        }
        String s = p.trim().toLowerCase(Locale.ROOT);
        return s.length() > 16 ? s.substring(0, 16) : s;
    }

    // ==================== 发货 ====================

    /** 道具发货推送（xpay_goods_deliver_notify） */
    public FulfillResult onDeliverNotify(Map<String, Object> msg) {
        String orderNo = WxMsg.str(msg.get("OutTradeNo"));
        Map<String, Object> pay = WxMsg.map(msg.get("WeChatPayInfo"));
        Map<String, Object> goods = WxMsg.map(msg.get("GoodsInfo"));
        Long paidTime = pay == null ? null : WxMsg.lng(pay.get("PaidTime"));
        PaidInfo info = new PaidInfo(WxMsg.integer(msg.get("Env")),
                goods == null ? null : WxMsg.str(goods.get("ProductId")),
                goods == null ? null : WxMsg.integer(goods.get("ActualPrice")),
                paidTime == null || paidTime <= 0 ? LocalDateTime.now().withNano(0) : toTime(paidTime),
                pay == null ? null : WxMsg.str(pay.get("MchOrderNo")),
                pay == null ? null : WxMsg.str(pay.get("TransactionId")),
                // 非微信支付渠道（苹果 IAP）没有 WeChatPayInfo
                pay == null ? PayOrder.CHANNEL_APPLE : PayOrder.CHANNEL_WXPAY);
        FulfillResult r = fulfill(orderNo, info);
        if (r == FulfillResult.UNKNOWN_ORDER) {
            log.error("发货推送的订单不存在 msg={}", msg);
            notifier.send(FeishuNotifier.Level.DANGER, "收到未知订单的支付推送",
                    "订单号：" + orderNo + "\n请到微信后台「虚拟支付 → 交易订单」核对，必要时手动退款");
        }
        return r;
    }

    /**
     * 发货：锁订单，待支付 / 已关闭的单标记已支付并开通模块；已支付过的直接返回（幂等）。
     * 已关闭的单也发货：钱已经收到了，以微信为准。
     */
    public FulfillResult fulfill(String orderNo, PaidInfo info) {
        if (orderNo == null) {
            return FulfillResult.UNKNOWN_ORDER;
        }
        PayOrder[] done = new PayOrder[1];
        ActivationService.Granted[] granted = new ActivationService.Granted[1];
        Commission[] commission = new Commission[1];
        FulfillResult r = tx.execute(s -> {
            PayOrder o = orderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery()
                    .eq(PayOrder::getOrderNo, orderNo).last("FOR UPDATE"));
            if (o == null) {
                return FulfillResult.UNKNOWN_ORDER;
            }
            if (o.getStatus() != PayOrder.PENDING && o.getStatus() != PayOrder.CLOSED) {
                return FulfillResult.ALREADY;
            }
            if (info.env() != null && !info.env().equals(o.getEnv())) {
                log.error("支付推送环境和订单不一致 order={} env={}", orderNo, info.env());
                return FulfillResult.REJECTED;
            }
            if (info.productId() != null && !info.productId().equals(o.getWxProductId())) {
                log.warn("支付推送的道具和订单不一致 order={} product={} expect={}", orderNo, info.productId(), o.getWxProductId());
            }
            ActivationService.Granted g = activationService.grantPurchase(o.getUserId(), o.getModuleId(), o.getId(),
                    o.getValidityType(), o.getValidDays(), o.getExpireDate(), "购买「" + o.getPlanName() + "」");
            int paid = info.paidAmount() != null ? info.paidAmount() : o.getAmount();
            orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate()
                    .set(PayOrder::getStatus, PayOrder.PAID)
                    .set(PayOrder::getPaidAt, info.paidAt() != null ? info.paidAt() : LocalDateTime.now().withNano(0))
                    .set(PayOrder::getPaidAmount, paid)
                    .set(info.wxOrderNo() != null, PayOrder::getWxOrderNo, info.wxOrderNo())
                    .set(info.transactionId() != null, PayOrder::getWxTransactionId, info.transactionId())
                    .set(PayOrder::getPayChannel, info.channel() != null ? info.channel()
                            : "ios".equals(o.getPlatform()) ? PayOrder.CHANNEL_APPLE : PayOrder.CHANNEL_WXPAY)
                    .set(PayOrder::getAccessBefore, g.before())
                    .set(PayOrder::getAccessAfter, g.after())
                    .set(PayOrder::getClosedAt, null)
                    .set(PayOrder::getCloseReason, null)
                    .set(PayOrder::getFailMsg, null)
                    .eq(PayOrder::getId, o.getId()));
            // 分销：买家是分销用户邀请来的，给邀请人记分成（同一事务，订单只记一次）
            commission[0] = distService.onOrderPaid(o.getId(), o.getUserId(), paid);
            done[0] = o;
            granted[0] = g;
            return FulfillResult.FULFILLED;
        });
        if (r == FulfillResult.FULFILLED) {
            PayOrder o = done[0];
            log.info("订单已支付并开通 order={} user={} module={} expire {} -> {}", o.getOrderNo(), o.getUserId(),
                    o.getModuleId(), granted[0].before(), granted[0].after());
            if (granted[0].after().equals(granted[0].before())) {
                notifier.send(FeishuNotifier.Level.WARN, "订单支付成功但没有延长有效期",
                        "订单号：" + o.getOrderNo() + "\n用户原有效期已晚于套餐到期日，建议联系用户或退款");
            }
            payNotifyService.onPaid(o.getId(), granted[0], commission[0]);
        }
        return r;
    }

    // ==================== 查单 / 关单 ====================

    /**
     * 向微信查一次单：已支付的补发货；微信侧已关闭的本地也关闭。mock 模式和查单失败时不变。
     *
     * @return 查询后的订单
     */
    public PayOrder sync(PayOrder o) {
        if (o.getStatus() != PayOrder.PENDING && o.getStatus() != PayOrder.CLOSED) {
            return o;
        }
        XpayClient.WxOrder w;
        try {
            w = xpay.queryOrder(miniApps.forOrder(o), o.getOpenid(), o.getEnv(), o.getOrderNo());
        } catch (BizException e) {
            log.info("查单失败 order={}：{}", o.getOrderNo(), e.getMessage());
            return o;
        }
        if (w == null) {
            return o;
        }
        if (w.paid()) {
            fulfill(o.getOrderNo(), new PaidInfo(o.getEnv(), null, w.paidFee() > 0 ? w.paidFee() : null,
                    w.paidTime() > 0 ? toTime(w.paidTime()) : null, w.wxOrderId(), w.wxpayOrderId(),
                    w.apple() ? PayOrder.CHANNEL_APPLE : PayOrder.CHANNEL_WXPAY));
        } else if (w.status() == XpayClient.WX_CLOSED && o.getStatus() == PayOrder.PENDING) {
            close(o.getId(), "微信侧已关闭");
        }
        return orderMapper.selectById(o.getId());
    }

    /** 关闭待支付的单（已支付的不动） */
    public void close(Long orderId, String reason) {
        orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate()
                .set(PayOrder::getStatus, PayOrder.CLOSED)
                .set(PayOrder::getClosedAt, LocalDateTime.now().withNano(0))
                .set(PayOrder::getCloseReason, reason)
                .eq(PayOrder::getId, orderId).eq(PayOrder::getStatus, PayOrder.PENDING));
    }

    /** 记下支付失败时微信返回的原始报错（只记待支付的单，后台订单详情里看） */
    public void recordFail(Long orderId, String failMsg) {
        orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate()
                .set(PayOrder::getFailMsg, failMsg)
                .eq(PayOrder::getId, orderId).eq(PayOrder::getStatus, PayOrder.PENDING));
    }

    /** 用户查看订单时同步（限频：同一单 2 秒一次） */
    public PayOrder syncThrottled(PayOrder o) {
        if (o.getStatus() != PayOrder.PENDING) {
            return o;
        }
        Boolean first = redis.opsForValue().setIfAbsent("pay:sync:" + o.getOrderNo(), "1", Duration.ofSeconds(2));
        return Boolean.TRUE.equals(first) ? sync(o) : o;
    }

    /** 待支付的单超过这么久还没付款就关闭（对账任务每分钟跑一次，先向微信查单确认没付才关） */
    public static final int PENDING_TIMEOUT_MINUTES = 10;

    /**
     * 对账：3 分钟 ~ 24 小时内的待支付单逐个查单（补发货）；超过 {@link #PENDING_TIMEOUT_MINUTES} 分钟仍未支付的关闭；
     * 超过 24 小时的直接关闭。已关闭的单之后再收到支付推送照样发货（见 {@link #fulfill}）。
     */
    public void reconcilePending() {
        LocalDateTime now = LocalDateTime.now();
        orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate()
                .set(PayOrder::getStatus, PayOrder.CLOSED)
                .set(PayOrder::getClosedAt, now.withNano(0))
                .set(PayOrder::getCloseReason, "超时未支付")
                .eq(PayOrder::getStatus, PayOrder.PENDING).lt(PayOrder::getCreatedAt, now.minusHours(24)));
        List<PayOrder> pending = orderMapper.selectList(Wrappers.<PayOrder>lambdaQuery()
                .eq(PayOrder::getStatus, PayOrder.PENDING)
                .between(PayOrder::getCreatedAt, now.minusHours(24), now.minusMinutes(3))
                .orderByAsc(PayOrder::getId).last("LIMIT 200"));
        for (PayOrder o : pending) {
            PayOrder after = sync(o);
            if (after.getStatus() == PayOrder.PENDING && o.getCreatedAt().isBefore(now.minusMinutes(PENDING_TIMEOUT_MINUTES))) {
                close(o.getId(), "超时未支付");
            }
        }
    }

    /** 开发环境（mock）模拟支付成功：走和发货推送一样的流程 */
    public FulfillResult mockPay(Long userId, String orderNo) {
        PayOrder o = BizException.notNull(findForUser(userId, orderNo), "订单不存在");
        BizException.throwIf(!xpay.mock(miniApps.forOrder(o)), "只有开发环境可以模拟支付");
        return fulfill(o.getOrderNo(), new PaidInfo(o.getEnv(), o.getWxProductId(), o.getAmount(),
                LocalDateTime.now().withNano(0), "mock-" + o.getOrderNo(), "mock-tx-" + o.getOrderNo(),
                "ios".equals(o.getPlatform()) ? PayOrder.CHANNEL_APPLE : PayOrder.CHANNEL_WXPAY));
    }

    public PayOrder findForUser(Long userId, String orderNo) {
        return orderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery()
                .eq(PayOrder::getOrderNo, orderNo).eq(PayOrder::getUserId, userId));
    }

    public String moduleName(Long moduleId) {
        ExamModule m = moduleId == null ? null : moduleMapper.selectById(moduleId);
        return m == null ? "" : m.getName();
    }

    static LocalDateTime toTime(long epochSeconds) {
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(epochSeconds), ZONE);
    }
}
