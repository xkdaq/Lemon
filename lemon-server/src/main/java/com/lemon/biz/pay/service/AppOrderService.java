package com.lemon.biz.pay.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.entity.PayRefund;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.pay.mapper.PayRefundMapper;
import com.lemon.common.BizException;
import com.lemon.common.PageResult;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 用户端「我的订单」：列表（不含已关闭的未支付单）、详情（含最近一次退款和能否申请退款）
 */
@Service
@RequiredArgsConstructor
public class AppOrderService {

    /** pay_order.fail_msg 的长度 */
    private static final int FAIL_MSG_MAX = 255;

    private final PayOrderMapper orderMapper;
    private final PayRefundMapper refundMapper;
    private final ExamModuleMapper moduleMapper;
    private final PayOrderService orderService;
    private final RefundService refundService;
    private final MiniAppService miniApps;

    public record RefundBrief(int status, int source, String reason, int amount, String rejectReason, String failReason,
                              @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                              @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime refundedAt) {
    }

    /**
     * statusText：待支付 / 已支付 / 退款审核中 / 退款中 / 已退款 / 部分退款 / 已关闭；
     * canRefund = false 时 refundHint 说明原因（未支付的单为空）
     */
    public record OrderVO(String orderNo, Long moduleId, String moduleName, String planName, int amount,
                          Integer paidAmount, int validityType, Integer validDays,
                          @JsonFormat(pattern = "yyyy-MM-dd") LocalDate expireDate,
                          int status, String statusText, boolean apple,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime paidAt,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime accessAfter,
                          int refundAmount, RefundBrief refund, boolean canRefund,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime refundDeadline, String refundHint) {
    }

    /**
     * 我的订单。小程序里只列在这个小程序下的单（没记 AppID 的老单算默认小程序的）；网页端不能下单，列全部。
     *
     * @param tab 空或 all：除已关闭外的全部；pending 待支付；paid 已支付（没退过款）；refund 退款中、已退款、部分退款
     */
    public PageResult<OrderVO> page(Long userId, String tab, long pageNum, long pageSize) {
        var query = Wrappers.<PayOrder>lambdaQuery()
                .eq(PayOrder::getUserId, userId).ne(PayOrder::getStatus, PayOrder.CLOSED).orderByDesc(PayOrder::getId);
        switch (tab == null ? "" : tab) {
            case "pending" -> query.eq(PayOrder::getStatus, PayOrder.PENDING);
            case "paid" -> query.eq(PayOrder::getStatus, PayOrder.PAID)
                    .and(w -> w.isNull(PayOrder::getRefundAmount).or().eq(PayOrder::getRefundAmount, 0));
            case "refund" -> query.and(w -> w.in(PayOrder::getStatus, PayOrder.REFUNDING, PayOrder.REFUNDED)
                    .or().gt(PayOrder::getRefundAmount, 0));
            default -> {
            }
        }
        MiniApp app = miniApps.current();
        if (app != null && app.isMini()) {
            String appid = app.getAppid() == null ? "" : app.getAppid();
            boolean isDefault = appid.isEmpty() || appid.equals(miniApps.defaultMini().getAppid());
            query.and(w -> w.eq(PayOrder::getAppid, appid)
                    .or(isDefault, x -> x.isNull(PayOrder::getAppid).or().eq(PayOrder::getAppid, "")));
        }
        var page = orderMapper.selectPage(new Page<>(pageNum, pageSize), query);
        Map<Long, String> modules = moduleMapper.selectList(null).stream()
                .collect(Collectors.toMap(ExamModule::getId, ExamModule::getName));
        List<Long> ids = page.getRecords().stream().map(PayOrder::getId).toList();
        Map<Long, PayRefund> latest = ids.isEmpty() ? Map.of() : refundMapper.selectList(Wrappers.<PayRefund>lambdaQuery()
                        .in(PayRefund::getOrderId, ids).ne(PayRefund::getStatus, PayRefund.CANCELED).orderByAsc(PayRefund::getId))
                .stream().collect(Collectors.toMap(PayRefund::getOrderId, Function.identity(), (a, b) -> b));
        return PageResult.of(page, o -> toVO(o, modules.get(o.getModuleId()), latest.get(o.getId()), false));
    }

    /**
     * 用户取消支付或支付失败后关闭这笔待支付的单。先向微信查一次，真付了就照常发货不关。
     *
     * @param errCode wx.requestVirtualPayment 的错误码；空或 -2 是用户取消
     * @param errMsg  微信返回的原始报错，用户取消的不记
     */
    public void close(Long userId, String orderNo, Integer errCode, String errMsg) {
        PayOrder o = BizException.notNull(orderService.findForUser(userId, orderNo), "订单不存在");
        if (o.getStatus() != PayOrder.PENDING) {
            return;
        }
        // 先记报错再查单：查单时微信侧已关闭的单会直接关掉，后面就记不上了
        String failMsg = failMsg(errCode, errMsg);
        if (failMsg != null) {
            orderService.recordFail(o.getId(), failMsg);
        }
        if (orderService.sync(o).getStatus() == PayOrder.PENDING) {
            orderService.close(o.getId(), closeReason(errCode));
        }
    }

    private static boolean canceled(Integer errCode) {
        return errCode == null || errCode == -2;
    }

    static String closeReason(Integer errCode) {
        return canceled(errCode) ? "用户取消支付" : "支付失败（" + errCode + "）";
    }

    /** 要记到订单上的原始报错；用户取消、没有报错内容时为 null，过长的截断 */
    static String failMsg(Integer errCode, String errMsg) {
        if (canceled(errCode) || errMsg == null || errMsg.isBlank()) {
            return null;
        }
        String s = errMsg.strip();
        return s.length() > FAIL_MSG_MAX ? s.substring(0, FAIL_MSG_MAX) : s;
    }

    /** 详情；sync = true 且待支付时先向微信查一次（支付完成后前端轮询用） */
    public OrderVO detail(Long userId, String orderNo, boolean sync) {
        PayOrder o = BizException.notNull(orderService.findForUser(userId, orderNo), "订单不存在");
        if (sync) {
            o = orderService.syncThrottled(o);
        }
        PayRefund r = refundMapper.selectOne(Wrappers.<PayRefund>lambdaQuery().eq(PayRefund::getOrderId, o.getId())
                .ne(PayRefund::getStatus, PayRefund.CANCELED).orderByDesc(PayRefund::getId).last("LIMIT 1"));
        return toVO(o, orderService.moduleName(o.getModuleId()), r, true);
    }

    private OrderVO toVO(PayOrder o, String moduleName, PayRefund r, boolean checkRefund) {
        String hint = null;
        boolean can = false;
        if (o.getStatus() == PayOrder.PAID) {
            hint = checkRefund ? refundService.cannotApply(o) : null;
            can = checkRefund && hint == null;
        }
        return new OrderVO(o.getOrderNo(), o.getModuleId(), moduleName, o.getPlanName(), o.getAmount(), o.getPaidAmount(),
                o.getValidityType(), o.getValidDays(), o.getExpireDate(), o.getStatus(), statusText(o, r), o.isApple(),
                o.getCreatedAt(), o.getPaidAt(), o.getAccessAfter(), o.getRefundAmount() == null ? 0 : o.getRefundAmount(),
                r == null ? null : new RefundBrief(r.getStatus(), r.getSource(), r.getReason(), r.getAmount(),
                        r.getRejectReason(), r.getFailReason(), r.getCreatedAt(), r.getRefundedAt()),
                can, refundService.deadline(o), hint);
    }

    public static String statusText(PayOrder o, PayRefund latest) {
        return switch (o.getStatus()) {
            case PayOrder.PENDING -> "待支付";
            case PayOrder.PAID -> latest != null && latest.getStatus() == PayRefund.REVIEWING ? "退款审核中"
                    : o.getRefundAmount() != null && o.getRefundAmount() > 0 ? "部分退款" : "已支付";
            case PayOrder.REFUNDING -> "退款中";
            case PayOrder.REFUNDED -> "已退款";
            default -> "已关闭";
        };
    }
}
