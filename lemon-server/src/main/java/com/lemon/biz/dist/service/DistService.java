package com.lemon.biz.dist.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.dist.entity.Commission;
import com.lemon.biz.dist.entity.Distributor;
import com.lemon.biz.dist.entity.Withdrawal;
import com.lemon.biz.dist.mapper.CommissionMapper;
import com.lemon.biz.dist.mapper.DistributorMapper;
import com.lemon.biz.dist.mapper.WithdrawalMapper;
import com.lemon.biz.notify.FeishuNotifier;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.common.BizException;
import com.lemon.common.PageResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 分销（一级）：邀请绑定、分成、退款扣回、余额、提现申请。规则见 docs/分销.md。
 * <ul>
 *   <li>只有新注册用户才绑定邀请人（注册时带邀请码），绑定后不变</li>
 *   <li>被邀请人在小程序买模块、支付成功时，按实付金额 × 分销用户当前比例（向下取整到分）给邀请人记一笔分成，立即可提现</li>
 *   <li>订单退款时按退款金额扣回（全额退款扣完）；余额 = 分成 − 扣回 − 待审核和已打款的提现，可以是负数</li>
 *   <li>停用的分销用户不再产生新分成，也看不到分销中心</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DistService {

    public static final String MIN_WITHDRAW = "dist.min_withdraw";
    private static final int DEFAULT_MIN_WITHDRAW_YUAN = 10;

    private final DistributorMapper distributorMapper;
    private final CommissionMapper commissionMapper;
    private final WithdrawalMapper withdrawalMapper;
    private final AppUserMapper userMapper;
    private final PayOrderMapper orderMapper;
    private final ExamModuleMapper moduleMapper;
    private final SysConfigService configService;
    private final FeishuNotifier notifier;
    private final TransactionTemplate tx;

    // ==================== 绑定 ====================

    /** 邀请码对应的启用中的分销用户 id；码无效返回 null（不影响注册） */
    public Long resolveInviter(String inviteCode) {
        if (inviteCode == null || inviteCode.isBlank()) {
            return null;
        }
        Distributor d = distributorMapper.selectOne(Wrappers.<Distributor>lambdaQuery()
                .eq(Distributor::getInviteCode, normalizeCode(inviteCode)));
        return d != null && d.active() ? d.getUserId() : null;
    }

    public static String normalizeCode(String code) {
        return code == null ? "" : code.trim().toUpperCase(java.util.Locale.ROOT);
    }

    // ==================== 分成 / 扣回（由支付、退款流程调用，在它们的事务里） ====================

    /** 分成金额：实付 × 比例%，向下取整到分 */
    public static int commissionOf(int paid, BigDecimal ratio) {
        if (paid <= 0 || ratio == null || ratio.signum() <= 0) {
            return 0;
        }
        return BigDecimal.valueOf(paid).multiply(ratio).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).intValue();
    }

    /**
     * 订单支付成功：买家有启用中的邀请人就记一笔分成（同一订单只记一次）
     *
     * @return 这次记的分成；没有分成或已经记过时为 null
     */
    public Commission onOrderPaid(Long orderId, Long buyerId, int paid) {
        AppUser buyer = userMapper.selectById(buyerId);
        if (buyer == null || buyer.getInviterId() == null) {
            return null;
        }
        Distributor d = distributorMapper.selectOne(Wrappers.<Distributor>lambdaQuery()
                .eq(Distributor::getUserId, buyer.getInviterId()));
        if (d == null || !d.active()) {
            return null;
        }
        int amount = commissionOf(paid, d.getRatio());
        if (amount <= 0) {
            return null;
        }
        Commission c = new Commission();
        c.setDistributorUserId(d.getUserId());
        c.setOrderId(orderId);
        c.setBuyerUserId(buyerId);
        c.setOrderAmount(paid);
        c.setRatio(d.getRatio());
        c.setAmount(amount);
        c.setReversedAmount(0);
        c.setStatus(Commission.VALID);
        try {
            commissionMapper.insert(c);
            log.info("分销分成 order={} distributor={} amount={}", orderId, d.getUserId(), amount);
            return c;
        } catch (DuplicateKeyException e) {
            log.info("订单 {} 已经记过分成", orderId);
            return null;
        }
    }

    /** 应扣回的总额：全额退款扣完；部分退款按 累计退款 × 比例 向下取整，不超过分成 */
    public static int reversedOf(Commission c, int totalRefunded, int paid) {
        if (totalRefunded >= paid) {
            return c.getAmount();
        }
        return Math.min(c.getAmount(), commissionOf(totalRefunded, c.getRatio()));
    }

    /** 订单退款成功：按累计退款扣回分成 */
    public void onRefund(Long orderId, int totalRefunded, int paid) {
        Commission c = commissionMapper.selectOne(Wrappers.<Commission>lambdaQuery()
                .eq(Commission::getOrderId, orderId).last("FOR UPDATE"));
        if (c == null) {
            return;
        }
        int reversed = reversedOf(c, totalRefunded, paid);
        if (reversed == c.getReversedAmount()) {
            return;
        }
        c.setReversedAmount(reversed);
        c.setStatus(reversed >= c.getAmount() ? Commission.REVERSED : Commission.VALID);
        commissionMapper.updateById(c);
        log.info("分销分成扣回 order={} distributor={} reversed={}", orderId, c.getDistributorUserId(), reversed);
    }

    // ==================== 统计 / 余额 ====================

    /** 金额都是分 */
    public record Totals(long commission, long withdrawn, long reviewing, long balance, long invited, long paidUsers) {
    }

    public Totals totals(Long userId) {
        long commission = sum(commissionMapper, new QueryWrapper<Commission>()
                .select("COALESCE(SUM(amount - reversed_amount), 0) AS v").eq("distributor_user_id", userId));
        long withdrawn = sum(withdrawalMapper, new QueryWrapper<Withdrawal>()
                .select("COALESCE(SUM(amount), 0) AS v").eq("distributor_user_id", userId).eq("status", Withdrawal.PAID));
        long reviewing = sum(withdrawalMapper, new QueryWrapper<Withdrawal>()
                .select("COALESCE(SUM(amount), 0) AS v").eq("distributor_user_id", userId).eq("status", Withdrawal.REVIEWING));
        long invited = userMapper.selectCount(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getInviterId, userId));
        long paidUsers = sum(commissionMapper, new QueryWrapper<Commission>()
                .select("COUNT(DISTINCT buyer_user_id) AS v").eq("distributor_user_id", userId));
        return new Totals(commission, withdrawn, reviewing, commission - withdrawn - reviewing, invited, paidUsers);
    }

    private static <T> long sum(com.baomidou.mybatisplus.core.mapper.BaseMapper<T> mapper, QueryWrapper<T> w) {
        List<Map<String, Object>> rows = mapper.selectMaps(w);
        Object v = rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).get("v");
        return v instanceof Number n ? n.longValue() : 0;
    }

    public int minWithdraw() {
        return Math.max(1, configService.getInt(MIN_WITHDRAW, DEFAULT_MIN_WITHDRAW_YUAN)) * 100;
    }

    // ==================== 用户端 ====================

    public record Payee(Integer method, String account, String realName, String qrcodeUrl) {
    }

    /** 分销中心首页；不是启用中的分销用户返回 null */
    public record Me(String inviteCode, BigDecimal ratio, Totals totals, int minWithdraw, Payee lastPayee) {
    }

    public Me me(Long userId) {
        Distributor d = activeDistributor(userId);
        if (d == null) {
            return null;
        }
        return new Me(d.getInviteCode(), d.getRatio(), totals(userId), minWithdraw(),
                d.getPayeeMethod() == null ? null
                        : new Payee(d.getPayeeMethod(), d.getPayeeAccount(), d.getPayeeName(), d.getPayeeQrcode()));
    }

    public Distributor activeDistributor(Long userId) {
        Distributor d = distributorMapper.selectOne(Wrappers.<Distributor>lambdaQuery().eq(Distributor::getUserId, userId));
        return d != null && d.active() ? d : null;
    }

    public Distributor requireActive(Long userId) {
        Distributor d = activeDistributor(userId);
        BizException.throwIf(d == null, "你还不是分销用户");
        return d;
    }

    public record CommissionVO(Long id, String buyerName, String moduleName, String planName, int orderAmount,
                               BigDecimal ratio, int amount, int reversedAmount, int status,
                               @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
    }

    public PageResult<CommissionVO> commissions(Long distributorUserId, long pageNum, long pageSize) {
        var page = commissionMapper.selectPage(new Page<>(pageNum, pageSize), Wrappers.<Commission>lambdaQuery()
                .eq(Commission::getDistributorUserId, distributorUserId).orderByDesc(Commission::getId));
        Set<Long> buyerIds = page.getRecords().stream().map(Commission::getBuyerUserId).collect(Collectors.toSet());
        Set<Long> orderIds = page.getRecords().stream().map(Commission::getOrderId).collect(Collectors.toSet());
        Map<Long, AppUser> buyers = buyerIds.isEmpty() ? Map.of() : userMapper.selectByIds(buyerIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        Map<Long, PayOrder> orders = orderIds.isEmpty() ? Map.of() : orderMapper.selectByIds(orderIds).stream()
                .collect(Collectors.toMap(PayOrder::getId, Function.identity()));
        Map<Long, String> modules = moduleNames();
        return PageResult.of(page, c -> {
            AppUser b = buyers.get(c.getBuyerUserId());
            PayOrder o = orders.get(c.getOrderId());
            return new CommissionVO(c.getId(), displayName(b), o == null ? null : modules.get(o.getModuleId()),
                    o == null ? null : o.getPlanName(), c.getOrderAmount(), c.getRatio(), c.getAmount(),
                    c.getReversedAmount(), c.getStatus(), c.getCreatedAt());
        });
    }

    /** 邀请的用户：用户端只给昵称和打码手机号 */
    public record InviteeVO(Long id, String name, String phone,
                            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime invitedAt, boolean paid,
                            long commission) {
    }

    public PageResult<InviteeVO> invitees(Long distributorUserId, long pageNum, long pageSize, boolean mask) {
        var page = userMapper.selectPage(new Page<>(pageNum, pageSize), Wrappers.<AppUser>lambdaQuery()
                .eq(AppUser::getInviterId, distributorUserId).orderByDesc(AppUser::getId));
        Set<Long> ids = page.getRecords().stream().map(AppUser::getId).collect(Collectors.toSet());
        Map<Long, Long> paid = ids.isEmpty() ? Map.of() : commissionMapper.selectMaps(new QueryWrapper<Commission>()
                        .select("buyer_user_id AS uid", "SUM(amount - reversed_amount) AS v")
                        .eq("distributor_user_id", distributorUserId).in("buyer_user_id", ids).groupBy("buyer_user_id"))
                .stream().collect(Collectors.toMap(m -> ((Number) m.get("uid")).longValue(), m -> ((Number) m.get("v")).longValue()));
        return PageResult.of(page, u -> new InviteeVO(u.getId(), mask ? u.getNickname() : displayName(u),
                mask ? maskPhone(u.getPhone()) : u.getPhone(), u.getInvitedAt() != null ? u.getInvitedAt() : u.getCreatedAt(),
                paid.containsKey(u.getId()), paid.getOrDefault(u.getId(), 0L)));
    }

    public PageResult<Withdrawal> withdrawals(Long distributorUserId, long pageNum, long pageSize) {
        return PageResult.of(withdrawalMapper.selectPage(new Page<>(pageNum, pageSize), Wrappers.<Withdrawal>lambdaQuery()
                .eq(Withdrawal::getDistributorUserId, distributorUserId).orderByDesc(Withdrawal::getId)));
    }

    /** 申请提现：同一时间只能有一个待审核；金额在 最低提现额 ~ 余额 之间 */
    public Long applyWithdraw(Long userId, int amount, int method, String account, String realName, String qrcodeUrl) {
        BizException.throwIf(method != Withdrawal.METHOD_WECHAT && method != Withdrawal.METHOD_ALIPAY, "请选择收款方式");
        String acc = account == null ? "" : account.trim();
        String name = realName == null ? "" : realName.trim();
        BizException.throwIf(acc.isEmpty(), method == Withdrawal.METHOD_WECHAT ? "请填写微信号" : "请填写支付宝账号");
        BizException.throwIf(method == Withdrawal.METHOD_ALIPAY && name.isEmpty(), "支付宝收款请填写真实姓名");
        String qr = qrcodeUrl == null || qrcodeUrl.isBlank() ? null : qrcodeUrl.trim();
        BizException.throwIf(qr != null && !qr.startsWith("/uploads/") && !qr.matches("^https?://.+/uploads/.+"), "收款码图片地址不正确");
        Withdrawal created = tx.execute(s -> {
            // 锁住分销用户这一行，避免并发申请把余额提超
            Distributor d = distributorMapper.selectOne(Wrappers.<Distributor>lambdaQuery()
                    .eq(Distributor::getUserId, userId).last("FOR UPDATE"));
            BizException.throwIf(d == null || !d.active(), "你还不是分销用户");
            BizException.throwIf(withdrawalMapper.exists(Wrappers.<Withdrawal>lambdaQuery()
                    .eq(Withdrawal::getDistributorUserId, userId).eq(Withdrawal::getStatus, Withdrawal.REVIEWING)),
                    "还有一笔提现在审核中，处理完后再申请");
            int min = minWithdraw();
            BizException.throwIf(amount < min, "最低提现 " + yuan(min) + " 元");
            long balance = totals(userId).balance();
            BizException.throwIf(amount > balance, "可提现余额不足（当前 " + yuan((int) Math.max(0, balance)) + " 元）");
            Withdrawal w = new Withdrawal();
            w.setDistributorUserId(userId);
            w.setAmount(amount);
            w.setMethod(method);
            w.setAccount(acc);
            w.setRealName(name.isEmpty() ? null : name);
            w.setQrcodeUrl(qr);
            w.setStatus(Withdrawal.REVIEWING);
            withdrawalMapper.insert(w);
            d.setPayeeMethod(method);
            d.setPayeeAccount(acc);
            d.setPayeeName(name.isEmpty() ? null : name);
            d.setPayeeQrcode(qr);
            distributorMapper.updateById(d);
            return w;
        });
        AppUser u = userMapper.selectById(userId);
        notifier.send(FeishuNotifier.Level.WARN, "新的分销提现申请",
                "用户：" + displayName(u) + (u == null || u.getPhone() == null ? "" : "（" + maskPhone(u.getPhone()) + "）")
                        + "\n金额：" + yuan(amount) + " 元\n收款：" + (method == Withdrawal.METHOD_WECHAT ? "微信 " : "支付宝 ") + acc
                        + (name.isEmpty() ? "" : "（" + name + "）") + "\n请到后台「提现审核」处理");
        return created.getId();
    }

    // ==================== 工具 ====================

    Map<Long, String> moduleNames() {
        return moduleMapper.selectList(null).stream().collect(Collectors.toMap(ExamModule::getId, ExamModule::getName));
    }

    public static String displayName(AppUser u) {
        if (u == null) {
            return "";
        }
        return u.getNickname() != null && !u.getNickname().isBlank() ? u.getNickname() : u.getUsername();
    }

    public static String maskPhone(String phone) {
        return phone == null || phone.length() < 7 ? phone : phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    public static String yuan(int fen) {
        return BigDecimal.valueOf(fen, 2).stripTrailingZeros().toPlainString();
    }
}
