package com.lemon.biz.pay.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.entity.PayRefund;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.pay.mapper.PayRefundMapper;
import com.lemon.biz.system.entity.SysAdmin;
import com.lemon.biz.system.mapper.SysAdminMapper;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.common.BizException;
import com.lemon.common.PhoneMask;
import com.lemon.common.PageQuery;
import com.lemon.common.PageResult;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 管理端：订单列表 / 详情 / 导出 / 汇总，退款申请列表
 */
@Service
@RequiredArgsConstructor
public class PayAdminService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int EXPORT_LIMIT = 20000;
    /** 个人主体小程序虚拟支付月收款限额（分） */
    public static final long MONTH_LIMIT = 100_000_00L;

    private final PayOrderMapper orderMapper;
    private final PayRefundMapper refundMapper;
    private final ExamModuleMapper moduleMapper;
    private final AppUserMapper userMapper;
    private final SysAdminMapper adminMapper;
    private final com.lemon.biz.dist.service.DistAdminService distAdminService;
    private final com.lemon.biz.miniapp.service.MiniAppService miniApps;

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class OrderQuery extends PageQuery {
        /** 订单号 / 微信单号 / 交易单号 / 手机号 / 用户名 */
        private String keyword;
        private Long moduleId;
        /** 0 待支付 1 已支付 2 已关闭 3 退款中 4 已退款 */
        private Integer status;
        /** 1 微信支付 2 苹果 */
        private Integer payChannel;
        /** 下单日期范围 */
        private LocalDate from;
        private LocalDate to;
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class RefundQuery extends PageQuery {
        /** 订单号 / 手机号 / 用户名 */
        private String keyword;
        /** 0 待审核 1 退款中 2 已退款 3 已拒绝 4 失败 5 已撤销 */
        private Integer status;
    }

    public record UserBrief(Long id, String username, String phone, String nickname) {
    }

    public record OrderVO(Long id, String orderNo, UserBrief user, Long moduleId, String moduleName, Long planId,
                          String planName, int amount, Integer paidAmount, int validityType, Integer validDays,
                          @JsonFormat(pattern = "yyyy-MM-dd") LocalDate expireDate, String platform, int env,
                          int status, String statusText, Integer payChannel,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime paidAt,
                          String wxOrderNo, String wxTransactionId,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime accessBefore,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime accessAfter,
                          int refundAmount,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime refundedAt,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime closedAt, String closeReason, String failMsg,
                          String openid, boolean hasPendingRefund, String appName) {
    }

    public record RefundVO(Long id, Long orderId, String orderNo, String refundNo, UserBrief user, String moduleName,
                           String planName, int orderAmount, int source, String reason, int amount, int status,
                           String adminName, String rejectReason, String failReason, String wxRefundId,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime paidAt,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime reviewedAt,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime refundedAt) {
    }

    /** commission：这笔订单给邀请人的分成，没有为 null */
    public record OrderDetail(OrderVO order, List<RefundVO> refunds, com.lemon.biz.dist.service.DistAdminService.OrderCommission commission) {
    }

    /** 金额都是分；monthLimit 为个人主体月收款限额 */
    public record Summary(long todayAmount, long todayCount, long yesterdayAmount, long yesterdayCount,
                          long monthAmount, long monthCount, long monthRefund, long monthLimit, long pendingRefunds) {
    }

    // ==================== 订单 ====================

    public PageResult<OrderVO> pageOrders(OrderQuery q) {
        var page = orderMapper.selectPage(q.toPage(), orderWrapper(q));
        Converter c = converter(page.getRecords());
        return PageResult.of(page, c::order);
    }

    public OrderDetail detail(Long id) {
        PayOrder o = BizException.notNull(orderMapper.selectById(id), "订单不存在");
        Converter c = converter(List.of(o));
        List<PayRefund> refunds = refundMapper.selectList(Wrappers.<PayRefund>lambdaQuery()
                .eq(PayRefund::getOrderId, id).orderByDesc(PayRefund::getId));
        Map<Long, String> admins = adminNames(refunds.stream().map(PayRefund::getAdminId).collect(Collectors.toSet()));
        return new OrderDetail(c.order(o), refunds.stream().map(r -> refundVO(r, o, c, admins)).toList(),
                distAdminService.ofOrder(o.getId()));
    }

    public Summary summary() {
        LocalDate today = LocalDate.now();
        long[] t = paidSum(today.atStartOfDay(), today.plusDays(1).atStartOfDay());
        long[] y = paidSum(today.minusDays(1).atStartOfDay(), today.atStartOfDay());
        LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
        long[] m = paidSum(monthStart, monthStart.plusMonths(1));
        return new Summary(t[0], t[1], y[0], y[1], m[0], m[1], refundSum(monthStart, monthStart.plusMonths(1)),
                MONTH_LIMIT, pendingRefunds());
    }

    /** [金额, 笔数]：这段时间内支付成功的订单（含后来退款的） */
    public long[] paidSum(LocalDateTime from, LocalDateTime to) {
        List<Map<String, Object>> rows = orderMapper.selectMaps(new QueryWrapper<PayOrder>()
                .select("COALESCE(SUM(COALESCE(paid_amount, amount)), 0) AS amt", "COUNT(*) AS cnt")
                .isNotNull("paid_at").ge("paid_at", from).lt("paid_at", to));
        Map<String, Object> r = rows.isEmpty() ? Map.of() : rows.get(0);
        return new long[]{num(r.get("amt")), num(r.get("cnt"))};
    }

    /** 按下单的小程序分：AppID（老订单为空串）→ [金额, 笔数]，这段时间内支付成功的订单（含后来退款的） */
    public Map<String, long[]> paidByApp(LocalDateTime from, LocalDateTime to) {
        Map<String, long[]> result = new java.util.LinkedHashMap<>();
        for (Map<String, Object> r : orderMapper.selectMaps(new QueryWrapper<PayOrder>()
                .select("COALESCE(appid, '') AS app", "COALESCE(SUM(COALESCE(paid_amount, amount)), 0) AS amt", "COUNT(*) AS cnt")
                .isNotNull("paid_at").ge("paid_at", from).lt("paid_at", to).groupBy("COALESCE(appid, '')"))) {
            result.put(String.valueOf(r.get("app")), new long[]{num(r.get("amt")), num(r.get("cnt"))});
        }
        return result;
    }

    /** 这段时间内退款成功的金额（分） */
    public long refundSum(LocalDateTime from, LocalDateTime to) {
        List<Map<String, Object>> rows = refundMapper.selectMaps(new QueryWrapper<PayRefund>()
                .select("COALESCE(SUM(amount), 0) AS amt")
                .eq("status", PayRefund.REFUNDED).ge("refunded_at", from).lt("refunded_at", to));
        return num(rows.isEmpty() ? null : rows.get(0).get("amt"));
    }

    public byte[] exportOrders(OrderQuery q) {
        List<PayOrder> rows = orderMapper.selectList(orderWrapper(q).last("LIMIT " + EXPORT_LIMIT));
        Converter c = converter(rows);
        StringBuilder sb = new StringBuilder("﻿订单号,用户名,手机号,模块,套餐,金额(元),实付(元),已退(元),状态,渠道,下单设备,下单时间,支付时间,开通前到期,开通后到期,微信单号,交易单号\n");
        for (PayOrder o : rows) {
            AppUser u = c.users.get(o.getUserId());
            sb.append(String.join(",", o.getOrderNo(), csv(u == null ? null : u.getUsername()),
                    csv(u == null ? null : PhoneMask.mask(u.getPhone())), csv(c.modules.get(o.getModuleId())), csv(o.getPlanName()),
                    RefundService.yuan(o.getAmount()), o.getPaidAmount() == null ? "" : RefundService.yuan(o.getPaidAmount()),
                    RefundService.yuan(o.getRefundAmount()), AppOrderService.statusText(o, null), channelText(o.getPayChannel()),
                    csv(o.getPlatform()), time(o.getCreatedAt()), time(o.getPaidAt()), time(o.getAccessBefore()),
                    time(o.getAccessAfter()), csv(o.getWxOrderNo()), csv(o.getWxTransactionId()))).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ==================== 退款 ====================

    public PageResult<RefundVO> pageRefunds(RefundQuery q) {
        LambdaQueryWrapper<PayRefund> w = Wrappers.<PayRefund>lambdaQuery()
                .eq(q.getStatus() != null, PayRefund::getStatus, q.getStatus())
                .orderByDesc(PayRefund::getId);
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            List<Long> orderIds = orderMapper.selectList(Wrappers.<PayOrder>lambdaQuery().select(PayOrder::getId)
                    .eq(PayOrder::getOrderNo, kw)).stream().map(PayOrder::getId).toList();
            List<Long> userIds = userIds(kw);
            w.and(x -> {
                x.eq(PayRefund::getRefundNo, kw);
                if (!orderIds.isEmpty()) {
                    x.or().in(PayRefund::getOrderId, orderIds);
                }
                if (!userIds.isEmpty()) {
                    x.or().in(PayRefund::getUserId, userIds);
                }
            });
        }
        var page = refundMapper.selectPage(q.toPage(), w);
        Set<Long> orderIds = page.getRecords().stream().map(PayRefund::getOrderId).collect(Collectors.toSet());
        Map<Long, PayOrder> orders = orderIds.isEmpty() ? Map.of() : orderMapper.selectByIds(orderIds).stream()
                .collect(Collectors.toMap(PayOrder::getId, Function.identity()));
        Converter c = converter(orders.values());
        Map<Long, String> admins = adminNames(page.getRecords().stream().map(PayRefund::getAdminId).collect(Collectors.toSet()));
        return PageResult.of(page, r -> refundVO(r, orders.get(r.getOrderId()), c, admins));
    }

    public long pendingRefunds() {
        return refundMapper.selectCount(Wrappers.<PayRefund>lambdaQuery().eq(PayRefund::getStatus, PayRefund.REVIEWING));
    }

    // ==================== 工具 ====================

    private LambdaQueryWrapper<PayOrder> orderWrapper(OrderQuery q) {
        LambdaQueryWrapper<PayOrder> w = Wrappers.<PayOrder>lambdaQuery()
                .eq(q.getModuleId() != null, PayOrder::getModuleId, q.getModuleId())
                .eq(q.getStatus() != null, PayOrder::getStatus, q.getStatus())
                .eq(q.getPayChannel() != null, PayOrder::getPayChannel, q.getPayChannel())
                .ge(q.getFrom() != null, PayOrder::getCreatedAt, q.getFrom() == null ? null : q.getFrom().atStartOfDay())
                .lt(q.getTo() != null, PayOrder::getCreatedAt, q.getTo() == null ? null : q.getTo().plusDays(1).atStartOfDay())
                .orderByDesc(PayOrder::getId);
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            List<Long> userIds = userIds(kw);
            w.and(x -> {
                x.eq(PayOrder::getOrderNo, kw).or().eq(PayOrder::getWxOrderNo, kw).or().eq(PayOrder::getWxTransactionId, kw);
                if (!userIds.isEmpty()) {
                    x.or().in(PayOrder::getUserId, userIds);
                }
            });
        }
        return w;
    }

    private List<Long> userIds(String kw) {
        return userMapper.selectList(Wrappers.<AppUser>lambdaQuery().select(AppUser::getId)
                        .eq(AppUser::getPhone, kw).or().eq(AppUser::getUsername, kw.toLowerCase()))
                .stream().map(AppUser::getId).toList();
    }

    /** apps：AppID → 小程序名称；defaultApp：没记 AppID 的老订单显示默认小程序的名称 */
    private record Converter(Map<Long, String> modules, Map<Long, AppUser> users, Set<Long> pendingRefundOrders,
                             Map<String, String> apps, String defaultApp) {

        OrderVO order(PayOrder o) {
            AppUser u = users.get(o.getUserId());
            return new OrderVO(o.getId(), o.getOrderNo(), u == null ? null : brief(u), o.getModuleId(),
                    modules.get(o.getModuleId()), o.getPlanId(), o.getPlanName(), o.getAmount(), o.getPaidAmount(),
                    o.getValidityType(), o.getValidDays(), o.getExpireDate(), o.getPlatform(), o.getEnv(), o.getStatus(),
                    AppOrderService.statusText(o, null), o.getPayChannel(), o.getCreatedAt(), o.getPaidAt(),
                    o.getWxOrderNo(), o.getWxTransactionId(), o.getAccessBefore(), o.getAccessAfter(),
                    o.getRefundAmount() == null ? 0 : o.getRefundAmount(), o.getRefundedAt(), o.getClosedAt(),
                    o.getCloseReason(), o.getFailMsg(), o.getOpenid(), pendingRefundOrders.contains(o.getId()),
                    o.getAppid() == null ? defaultApp : apps.getOrDefault(o.getAppid(), o.getAppid()));
        }
    }

    private Converter converter(Collection<PayOrder> orders) {
        Map<Long, String> modules = moduleMapper.selectList(null).stream()
                .collect(Collectors.toMap(ExamModule::getId, ExamModule::getName));
        Set<Long> userIds = orders.stream().map(PayOrder::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, AppUser> users = userIds.isEmpty() ? Map.of() : userMapper.selectByIds(userIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        Set<Long> ids = orders.stream().map(PayOrder::getId).collect(Collectors.toSet());
        Set<Long> pending = ids.isEmpty() ? Set.of() : refundMapper.selectList(Wrappers.<PayRefund>lambdaQuery()
                        .select(PayRefund::getOrderId).in(PayRefund::getOrderId, ids).eq(PayRefund::getStatus, PayRefund.REVIEWING))
                .stream().map(PayRefund::getOrderId).collect(Collectors.toSet());
        Map<String, String> apps = miniApps.minis().stream()
                .collect(Collectors.toMap(com.lemon.biz.miniapp.entity.MiniApp::getAppid,
                        com.lemon.biz.miniapp.entity.MiniApp::getName, (a, b) -> a));
        return new Converter(modules, users, pending, apps, miniApps.defaultMini().getName());
    }

    private RefundVO refundVO(PayRefund r, PayOrder o, Converter c, Map<Long, String> admins) {
        AppUser u = c.users.get(r.getUserId());
        return new RefundVO(r.getId(), r.getOrderId(), o == null ? null : o.getOrderNo(), r.getRefundNo(),
                u == null ? null : brief(u), o == null ? null : c.modules.get(o.getModuleId()),
                o == null ? null : o.getPlanName(), o == null ? 0 : o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount(),
                r.getSource(), r.getReason(), r.getAmount(), r.getStatus(),
                r.getAdminId() == null ? null : admins.get(r.getAdminId()), r.getRejectReason(), r.getFailReason(),
                r.getWxRefundId(), o == null ? null : o.getPaidAt(), r.getCreatedAt(), r.getReviewedAt(), r.getRefundedAt());
    }

    private Map<Long, String> adminNames(Set<Long> ids) {
        Set<Long> nonNull = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        return nonNull.isEmpty() ? Map.of() : adminMapper.selectByIds(nonNull).stream()
                .collect(Collectors.toMap(SysAdmin::getId, a -> a.getNickname() != null ? a.getNickname() : a.getUsername()));
    }

    private static UserBrief brief(AppUser u) {
        return new UserBrief(u.getId(), u.getUsername(), u.getPhone(), u.getNickname());
    }

    private static String channelText(Integer c) {
        return c == null ? "" : c == PayOrder.CHANNEL_APPLE ? "苹果" : "微信支付";
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0;
    }

    private static String time(LocalDateTime t) {
        return t == null ? "" : t.format(TIME);
    }

    private static String csv(String v) {
        if (v == null) {
            return "";
        }
        String s = v.replace("\"", "\"\"");
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s;
        }
        return s.contains(",") || s.contains("\n") || s.contains("\"") ? "\"" + s + "\"" : s;
    }
}
