package com.lemon.biz.pay.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.access.service.ActivationService;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.notify.FeishuNotifier;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.entity.PayRefund;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.pay.mapper.PayRefundMapper;
import com.lemon.biz.pay.wx.WxMsg;
import com.lemon.biz.pay.wx.XpayClient;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.common.BizException;
import com.lemon.common.PhoneMask;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 退款。
 * <ul>
 *   <li>用户申请：默认不开放（系统参数 app.refund_days = 0，虚拟商品购买后不支持退款，有问题找客服、由后台退款）；
 *       设为 N 天时，已支付、非苹果支付、支付后 N 天内可以申请，同一订单同时只能有一个进行中的申请，可撤销</li>
 *   <li>后台同意（金额默认全额，可改小）→ 调微信 refund_order 启动退款 → 退款推送 / 查单得到结果；后台也可直接对订单发起退款</li>
 *   <li>苹果支付的订单只能用户向 Apple 申请；Apple 退款成功后微信同样推送 xpay_refund_notify，这里补一条「苹果退款」记录</li>
 *   <li>全额退完后收回该订单开通的时长；部分退款（补偿）不收回</li>
 * </ul>
 * 加锁顺序统一为：订单 → 退款 → 模块权限。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundService {

    /** 默认不开放用户申请退款（2026-11-30 起：虚拟商品购买后不支持退款，确需退款联系客服由后台处理） */
    private static final int DEFAULT_REFUND_DAYS = 0;
    /** 不开放用户申请时，订单详情里的提示 */
    public static final String NO_REFUND_HINT = "虚拟商品购买后不支持退款，如有问题请联系客服";

    private final PayOrderMapper orderMapper;
    private final PayRefundMapper refundMapper;
    private final AppUserMapper userMapper;
    private final ActivationService activationService;
    private final PayOrderService orderService;
    private final XpayClient xpay;
    private final MiniAppService miniApps;
    private final SysConfigService configService;
    private final FeishuNotifier notifier;
    private final TransactionTemplate tx;
    private final com.lemon.biz.dist.service.DistService distService;

    public int refundDays() {
        return Math.max(0, configService.getInt(SysConfigService.REFUND_DAYS, DEFAULT_REFUND_DAYS));
    }

    /** 申请截止时间：苹果单、未支付、退款功能关闭时为 null */
    public LocalDateTime deadline(PayOrder o) {
        int days = refundDays();
        return days == 0 || o.getPaidAt() == null || o.isApple() ? null : o.getPaidAt().plusDays(days);
    }

    /** 进行中的退款（待审核或退款中） */
    public PayRefund active(Long orderId) {
        return refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery().eq(PayRefund::getOrderId, orderId)
                .in(PayRefund::getStatus, PayRefund.REVIEWING, PayRefund.REFUNDING)
                .orderByDesc(PayRefund::getId).last("LIMIT 1"));
    }

    /** 用户当前能不能申请退款；不能时返回原因 */
    public String cannotApply(PayOrder o) {
        if (o.getStatus() != PayOrder.PAID) {
            return o.getStatus() == PayOrder.REFUNDING ? "退款处理中" : o.getStatus() == PayOrder.REFUNDED ? "已退款" : "订单未支付";
        }
        if (refundDays() == 0) {
            return NO_REFUND_HINT;
        }
        if (o.isApple()) {
            return "iPhone 购买的订单通过 Apple 支付，请向 Apple 申请退款";
        }
        if (o.getRefundAmount() != null && o.getRefundAmount() > 0) {
            return "该订单已退过款，如有问题请联系客服";
        }
        LocalDateTime deadline = deadline(o);
        if (deadline == null) {
            return NO_REFUND_HINT;
        }
        if (LocalDateTime.now().isAfter(deadline)) {
            return "已超过 " + refundDays() + " 天的退款申请期限，如有问题请联系客服";
        }
        if (active(o.getId()) != null) {
            return "已经提交过退款申请，请等待处理";
        }
        if (refundMapper.selectCount(Wrappers.<PayRefund>lambdaQuery().eq(PayRefund::getOrderId, o.getId())
                .eq(PayRefund::getSource, PayRefund.SOURCE_USER)) >= 3) {
            return "申请次数过多，如有问题请联系客服";
        }
        return null;
    }

    // ==================== 用户 ====================

    public void apply(Long userId, String orderNo, String reason) {
        BizException.throwIf(reason == null || reason.isBlank(), "请填写退款原因");
        PayRefund created = tx.execute(s -> {
            PayOrder o = lockOrderOfUser(userId, orderNo);
            String why = cannotApply(o);
            BizException.throwIf(why != null, why);
            PayRefund r = new PayRefund();
            r.setOrderId(o.getId());
            r.setUserId(userId);
            r.setRefundNo(PayOrderService.newNo("RF"));
            r.setSource(PayRefund.SOURCE_USER);
            r.setReason(reason.strip());
            r.setAmount(remaining(o));
            r.setStatus(PayRefund.REVIEWING);
            refundMapper.insert(r);
            return r;
        });
        PayOrder o = orderMapper.selectById(created.getOrderId());
        AppUser u = userMapper.selectById(userId);
        notifier.send(FeishuNotifier.Level.WARN, "新的退款申请",
                "用户：" + (u == null ? userId : u.getUsername() + (u.getPhone() == null ? "" : "（" + PhoneMask.mask(u.getPhone()) + "）"))
                        + "\n订单：" + o.getOrderNo() + " · " + orderService.moduleName(o.getModuleId()) + "「" + o.getPlanName() + "」"
                        + "\n金额：" + yuan(created.getAmount()) + " 元\n原因：" + created.getReason() + "\n请到后台「退款申请」处理");
    }

    /** 撤销待审核的申请 */
    public void cancel(Long userId, String orderNo) {
        tx.executeWithoutResult(s -> {
            PayOrder o = lockOrderOfUser(userId, orderNo);
            PayRefund r = refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery().eq(PayRefund::getOrderId, o.getId())
                    .eq(PayRefund::getStatus, PayRefund.REVIEWING).last("LIMIT 1 FOR UPDATE"));
            BizException.throwIf(r == null, "没有待审核的退款申请");
            r.setStatus(PayRefund.CANCELED);
            refundMapper.updateById(r);
        });
    }

    // ==================== 后台 ====================

    /** 同意退款申请：amount 为空时退剩余全部 */
    public void approve(Long adminId, Long refundId, Integer amount) {
        PayRefund pre = BizException.notNull(refundMapper.selectById(refundId), "退款申请不存在");
        tx.executeWithoutResult(s -> {
            PayOrder o = lockOrder(pre.getOrderId());
            PayRefund r = refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery()
                    .eq(PayRefund::getId, refundId).last("FOR UPDATE"));
            BizException.throwIf(r.getStatus() != PayRefund.REVIEWING, "该申请已经处理过了");
            BizException.throwIf(o.getStatus() != PayOrder.PAID, "订单当前状态不能退款");
            int fee = amount == null ? remaining(o) : amount;
            BizException.throwIf(fee < 1 || fee > remaining(o), "退款金额需在 0.01~" + yuan(remaining(o)) + " 元之间");
            r.setAmount(fee);
            r.setAdminId(adminId);
            startRefund(o, r, true);
        });
        finishMock(refundId);
    }

    public void reject(Long adminId, Long refundId, String reason) {
        BizException.throwIf(reason == null || reason.isBlank(), "请填写拒绝理由（用户能看到）");
        PayRefund pre = BizException.notNull(refundMapper.selectById(refundId), "退款申请不存在");
        tx.executeWithoutResult(s -> {
            lockOrder(pre.getOrderId());
            PayRefund r = refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery()
                    .eq(PayRefund::getId, refundId).last("FOR UPDATE"));
            BizException.throwIf(r.getStatus() != PayRefund.REVIEWING, "该申请已经处理过了");
            r.setStatus(PayRefund.REJECTED);
            r.setAdminId(adminId);
            r.setRejectReason(reason.strip());
            r.setReviewedAt(LocalDateTime.now().withNano(0));
            refundMapper.updateById(r);
        });
    }

    /** 后台直接对订单发起退款（不经过用户申请） */
    public void adminRefund(Long adminId, Long orderId, Integer amount, String remark) {
        Long[] id = new Long[1];
        tx.executeWithoutResult(s -> {
            PayOrder o = lockOrder(orderId);
            BizException.throwIf(o.getStatus() != PayOrder.PAID, "只有已支付的订单可以退款");
            BizException.throwIf(o.isApple(), "苹果支付的订单不能由我们退款，需用户向 Apple 申请");
            PayRefund pending = active(o.getId());
            BizException.throwIf(pending != null && pending.getStatus() == PayRefund.REVIEWING,
                    "该订单有待审核的退款申请，请在「退款申请」里处理");
            BizException.throwIf(pending != null, "该订单正在退款中");
            int fee = amount == null ? remaining(o) : amount;
            BizException.throwIf(fee < 1 || fee > remaining(o), "退款金额需在 0.01~" + yuan(remaining(o)) + " 元之间");
            PayRefund r = new PayRefund();
            r.setOrderId(o.getId());
            r.setUserId(o.getUserId());
            r.setRefundNo(PayOrderService.newNo("RF"));
            r.setSource(PayRefund.SOURCE_ADMIN);
            r.setReason(remark == null || remark.isBlank() ? null : remark.strip());
            r.setAmount(fee);
            r.setAdminId(adminId);
            r.setStatus(PayRefund.REVIEWING);
            refundMapper.insert(r);
            startRefund(o, r, false);
            id[0] = r.getId();
        });
        finishMock(id[0]);
    }

    /** 调微信启动退款（在事务里：微信报错则整个回滚，申请保持原状态） */
    private void startRefund(PayOrder o, PayRefund r, boolean userInitiated) {
        XpayClient.RefundResult result = xpay.refundOrder(miniApps.forOrder(o), o.getOpenid(), o.getEnv(), o.getOrderNo(),
                r.getRefundNo(), remaining(o), r.getAmount(), userInitiated);
        r.setStatus(PayRefund.REFUNDING);
        r.setWxRefundId(result.refundWxOrderId());
        r.setReviewedAt(LocalDateTime.now().withNano(0));
        refundMapper.updateById(r);
        orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate().set(PayOrder::getStatus, PayOrder.REFUNDING)
                .eq(PayOrder::getId, o.getId()));
    }

    /** mock 模式没有退款推送：启动后直接当成功 */
    private void finishMock(Long refundId) {
        PayRefund r = refundId == null ? null : refundMapper.selectById(refundId);
        PayOrder o = r == null ? null : orderMapper.selectById(r.getOrderId());
        if (o != null && xpay.mock(miniApps.forOrder(o))) {
            complete(r.getOrderId(), r.getRefundNo(), true, r.getAmount(), null, null);
        }
    }

    // ==================== 退款结果 ====================

    /** 退款推送（xpay_refund_notify）：包括我们发起的、微信后台手动退的、苹果退的 */
    public void onRefundNotify(Map<String, Object> msg) {
        String refundNo = WxMsg.str(msg.get("MchRefundId"));
        String orderNo = WxMsg.str(msg.get("MchOrderId"));
        boolean ok = Integer.valueOf(0).equals(WxMsg.integer(msg.get("RetCode")));
        Integer fee = WxMsg.integer(msg.get("RefundFee"));
        String wxRefundId = WxMsg.str(msg.get("WxRefundId"));
        PayRefund r = refundNo == null ? null : refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery()
                .eq(PayRefund::getRefundNo, refundNo));
        if (r == null) {
            // 不是我们发起的：苹果退款，或者在微信后台手动退的
            PayOrder o = orderNo == null ? null : orderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery()
                    .eq(PayOrder::getOrderNo, orderNo));
            if (o == null) {
                String wxOrderId = WxMsg.str(msg.get("WxOrderId"));
                o = wxOrderId == null ? null : orderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery()
                        .eq(PayOrder::getWxOrderNo, wxOrderId).last("LIMIT 1"));
            }
            if (o == null) {
                log.error("退款推送找不到订单 msg={}", msg);
                notifier.send(FeishuNotifier.Level.DANGER, "收到未知订单的退款推送", "推送内容：" + msg);
                return;
            }
            if (!ok) {
                log.warn("外部退款失败 order={} msg={}", o.getOrderNo(), msg);
                return;
            }
            r = createExternal(o, refundNo, fee, wxRefundId);
            if (r == null) {
                return;
            }
        }
        complete(r.getOrderId(), r.getRefundNo(), ok, fee, WxMsg.str(msg.get("RetMsg")), wxRefundId);
    }

    /** 补一条外部退款记录（苹果 / 微信后台），同一个退款单号只建一次 */
    private PayRefund createExternal(PayOrder o, String refundNo, Integer fee, String wxRefundId) {
        return tx.execute(s -> {
            lockOrder(o.getId());
            String no = refundNo != null ? refundNo : (wxRefundId != null ? "WX" + wxRefundId : PayOrderService.newNo("RF"));
            if (no.length() > 32) {
                no = no.substring(0, 32);
            }
            PayRefund exist = refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery().eq(PayRefund::getRefundNo, no));
            if (exist != null) {
                return exist;
            }
            PayRefund r = new PayRefund();
            r.setOrderId(o.getId());
            r.setUserId(o.getUserId());
            r.setRefundNo(no);
            r.setSource(o.isApple() ? PayRefund.SOURCE_APPLE : PayRefund.SOURCE_ADMIN);
            r.setReason(o.isApple() ? "用户向 Apple 申请的退款" : "在微信后台发起的退款");
            r.setAmount(fee != null ? fee : remaining(o));
            r.setStatus(PayRefund.REFUNDING);
            r.setWxRefundId(wxRefundId);
            refundMapper.insert(r);
            return r;
        });
    }

    /**
     * 退款结果落地（幂等）：成功则累加已退金额，全额退完收回时长；失败则订单回到已支付。
     */
    public void complete(Long orderId, String refundNo, boolean ok, Integer fee, String failReason, String wxRefundId) {
        boolean[] revoked = new boolean[1];
        PayOrder[] order = new PayOrder[1];
        tx.executeWithoutResult(s -> {
            PayOrder o = lockOrder(orderId);
            PayRefund r = refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery()
                    .eq(PayRefund::getRefundNo, refundNo).last("FOR UPDATE"));
            if (r == null || r.getStatus() == PayRefund.REFUNDED || r.getStatus() == PayRefund.FAILED) {
                return;
            }
            LocalDateTime now = LocalDateTime.now().withNano(0);
            if (wxRefundId != null) {
                r.setWxRefundId(wxRefundId);
            }
            if (!ok) {
                r.setStatus(PayRefund.FAILED);
                r.setFailReason(failReason == null ? "微信退款失败" : failReason);
                refundMapper.updateById(r);
                if (o.getStatus() == PayOrder.REFUNDING) {
                    orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate().set(PayOrder::getStatus, PayOrder.PAID)
                            .eq(PayOrder::getId, o.getId()));
                }
                return;
            }
            int refunded = fee != null && fee > 0 ? fee : r.getAmount();
            r.setStatus(PayRefund.REFUNDED);
            r.setAmount(refunded);
            r.setRefundedAt(now);
            refundMapper.updateById(r);
            int total = (o.getRefundAmount() == null ? 0 : o.getRefundAmount()) + refunded;
            boolean full = total >= paid(o);
            orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate()
                    .set(PayOrder::getRefundAmount, total)
                    .set(PayOrder::getRefundedAt, now)
                    .set(PayOrder::getStatus, full ? PayOrder.REFUNDED : PayOrder.PAID)
                    .eq(PayOrder::getId, o.getId()));
            // 分销：按累计退款扣回邀请人的分成
            distService.onRefund(o.getId(), total, paid(o));
            if (full) {
                activationService.revokeRefund(o.getUserId(), o.getModuleId(), o.getId(), grantedDuration(o),
                        "退款收回「" + o.getPlanName() + "」");
                revoked[0] = true;
            }
            order[0] = o;
        });
        if (order[0] != null) {
            log.info("订单退款完成 order={} refund={} revoke={}", order[0].getOrderNo(), refundNo, revoked[0]);
        }
    }

    /** 这笔订单实际开通的时长：开通后到期时间 − max(开通前到期时间, 支付时间) */
    static Duration grantedDuration(PayOrder o) {
        if (o.getAccessAfter() == null) {
            return Duration.ZERO;
        }
        LocalDateTime start = o.getPaidAt();
        if (o.getAccessBefore() != null && (start == null || o.getAccessBefore().isAfter(start))) {
            start = o.getAccessBefore();
        }
        if (start == null || !o.getAccessAfter().isAfter(start)) {
            return Duration.ZERO;
        }
        return Duration.between(start, o.getAccessAfter());
    }

    /** 对账：退款中的单用退款单号查结果（推送丢了的兜底） */
    public void syncRefunding() {
        List<PayRefund> list = refundMapper.selectList(Wrappers.<PayRefund>lambdaQuery()
                .eq(PayRefund::getStatus, PayRefund.REFUNDING)
                .lt(PayRefund::getUpdatedAt, LocalDateTime.now().minusMinutes(2))
                .orderByAsc(PayRefund::getId).last("LIMIT 50"));
        for (PayRefund r : list) {
            PayOrder o = orderMapper.selectById(r.getOrderId());
            try {
                XpayClient.WxOrder w = xpay.queryOrder(miniApps.forOrder(o), o.getOpenid(), o.getEnv(), r.getRefundNo());
                if (w == null) {
                    continue;
                }
                if (w.refundDone()) {
                    complete(o.getId(), r.getRefundNo(), true, w.refundFee() > 0 ? w.refundFee() : null, null, w.wxOrderId());
                } else if (w.status() == XpayClient.WX_REFUND_FAILED) {
                    complete(o.getId(), r.getRefundNo(), false, null, "微信退款失败", w.wxOrderId());
                }
            } catch (BizException e) {
                log.info("查询退款单失败 refund={}：{}", r.getRefundNo(), e.getMessage());
            }
        }
    }

    /**
     * 苹果退款问询（xpay_subscribe_ios_refund_query_notify，3 秒内应答）：
     * 开放了用户退款（app.refund_days > 0）且在期限内建议退款（0），否则拒绝（1）。最终由 Apple 决定，退款成功会再收到退款推送。
     */
    public Map<String, Object> iosRefundQuery(Map<String, Object> msg) {
        String payOrderId = WxMsg.str(msg.get("pay_order_id"));
        PayOrder o = payOrderId == null ? null : orderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery()
                .eq(PayOrder::getOrderNo, payOrderId).or().eq(PayOrder::getWxOrderNo, payOrderId).last("LIMIT 1"));
        int days = refundDays();
        if (o == null || o.getPaidAt() == null) {
            return Map.of("result_code", 0, "result_info", "未找到订单", "evidence", "系统中没有找到该订单，交由 Apple 判断");
        }
        boolean inWindow = days > 0 && LocalDateTime.now().isBefore(o.getPaidAt().plusDays(days));
        log.info("苹果退款问询 order={} inWindow={} reason={}", o.getOrderNo(), inWindow, msg.get("refund_request_reason"));
        return inWindow
                ? Map.of("result_code", 0, "result_info", "在退款期限内", "evidence",
                "订单 " + o.getOrderNo() + " 支付于 " + o.getPaidAt() + "，在 " + days + " 天退款期限内，同意退款")
                : Map.of("result_code", 1, "result_info", days == 0 ? "虚拟商品不支持退款" : "超过退款期限", "evidence",
                "订单 " + o.getOrderNo() + " 支付于 " + o.getPaidAt() + "，购买的题库模块为虚拟商品，支付后已立即开通可用；"
                        + (days == 0 ? "用户购买前已勾选同意小程序内《购买须知》（虚拟商品购买后不支持退款）"
                        : "已超过 " + days + " 天退款期限（见小程序内《购买须知》）"));
    }

    // ==================== 工具 ====================

    private PayOrder lockOrder(Long orderId) {
        return BizException.notNull(orderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery()
                .eq(PayOrder::getId, orderId).last("FOR UPDATE")), "订单不存在");
    }

    private PayOrder lockOrderOfUser(Long userId, String orderNo) {
        return BizException.notNull(orderMapper.selectOne(Wrappers.<PayOrder>lambdaQuery()
                .eq(PayOrder::getOrderNo, orderNo).eq(PayOrder::getUserId, userId).last("FOR UPDATE")), "订单不存在");
    }

    private static int paid(PayOrder o) {
        return o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
    }

    /** 剩余可退金额（分） */
    public static int remaining(PayOrder o) {
        return Math.max(0, paid(o) - (o.getRefundAmount() == null ? 0 : o.getRefundAmount()));
    }

    public static String yuan(Integer fen) {
        if (fen == null) {
            return "0";
        }
        return java.math.BigDecimal.valueOf(fen, 2).stripTrailingZeros().toPlainString();
    }
}
