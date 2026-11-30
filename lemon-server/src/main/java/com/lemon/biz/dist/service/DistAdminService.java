package com.lemon.biz.dist.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.dist.entity.Commission;
import com.lemon.biz.dist.entity.Distributor;
import com.lemon.biz.dist.entity.Withdrawal;
import com.lemon.biz.dist.mapper.CommissionMapper;
import com.lemon.biz.dist.mapper.DistributorMapper;
import com.lemon.biz.dist.mapper.WithdrawalMapper;
import com.lemon.biz.system.entity.SysAdmin;
import com.lemon.biz.system.mapper.SysAdminMapper;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.common.BizException;
import com.lemon.common.PageQuery;
import com.lemon.common.PageResult;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * 管理端分销：设置分销用户和比例、查看邀请和分成、提现审核（线下转账后手动标记已打款）
 */
@Service
@RequiredArgsConstructor
public class DistAdminService {

    /** 邀请码字符：去掉容易看错的 0 O 1 I L */
    private static final String CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DistributorMapper distributorMapper;
    private final CommissionMapper commissionMapper;
    private final WithdrawalMapper withdrawalMapper;
    private final AppUserMapper userMapper;
    private final SysAdminMapper adminMapper;
    private final DistService distService;
    private final TransactionTemplate tx;

    public record UserBrief(Long id, String username, String phone, String nickname) {
    }

    public record DistributorVO(Long id, UserBrief user, String inviteCode, BigDecimal ratio, int status, String remark,
                                DistService.Totals totals,
                                @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class DistributorQuery extends PageQuery {
        /** 手机号 / 用户名 / 邀请码 */
        private String keyword;
        private Integer status;
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class WithdrawalQuery extends PageQuery {
        /** 手机号 / 用户名 */
        private String keyword;
        /** 0 待审核 1 已打款 2 已拒绝 */
        private Integer status;
    }

    public record WithdrawalVO(Long id, UserBrief user, int amount, int method, String account, String realName,
                               String qrcodeUrl, int status, String adminName, String rejectReason, String transferNote,
                               long balance,
                               @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                               @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime reviewedAt,
                               @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime paidAt) {
    }

    // ==================== 分销用户 ====================

    public PageResult<DistributorVO> page(DistributorQuery q) {
        LambdaQueryWrapper<Distributor> w = Wrappers.<Distributor>lambdaQuery()
                .eq(q.getStatus() != null, Distributor::getStatus, q.getStatus())
                .orderByDesc(Distributor::getId);
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            List<Long> userIds = userIds(kw);
            w.and(x -> {
                x.eq(Distributor::getInviteCode, DistService.normalizeCode(kw));
                if (!userIds.isEmpty()) {
                    x.or().in(Distributor::getUserId, userIds);
                }
            });
        }
        var page = distributorMapper.selectPage(q.toPage(), w);
        Map<Long, AppUser> users = users(page.getRecords().stream().map(Distributor::getUserId).collect(Collectors.toSet()));
        return PageResult.of(page, d -> toVO(d, users.get(d.getUserId())));
    }

    public DistributorVO get(Long id) {
        Distributor d = BizException.notNull(distributorMapper.selectById(id), "分销用户不存在");
        return toVO(d, userMapper.selectById(d.getUserId()));
    }

    /** 设为分销用户：生成邀请码；已经是分销用户的在列表里改 */
    public Long create(Long adminId, Long userId, BigDecimal ratio, String remark) {
        AppUser u = BizException.notNull(userMapper.selectById(userId), "用户不存在");
        BizException.throwIf(distributorMapper.exists(Wrappers.<Distributor>lambdaQuery().eq(Distributor::getUserId, userId)),
                "「" + DistService.displayName(u) + "」已经是分销用户，在列表里修改即可");
        checkRatio(ratio);
        Distributor d = new Distributor();
        d.setUserId(userId);
        d.setRatio(ratio);
        d.setStatus(Distributor.ON);
        d.setRemark(trim(remark));
        d.setAdminId(adminId);
        for (int tries = 0; ; tries++) {
            d.setInviteCode(randomCode());
            try {
                distributorMapper.insert(d);
                return d.getId();
            } catch (DuplicateKeyException e) {
                BizException.throwIf(tries >= 5, "生成邀请码失败，请重试");
                BizException.throwIf(distributorMapper.exists(Wrappers.<Distributor>lambdaQuery()
                        .eq(Distributor::getUserId, userId)), "该用户已经是分销用户");
                d.setId(null);
            }
        }
    }

    /** 改比例（只影响以后的订单）、启用 / 停用、备注 */
    public void update(Long id, BigDecimal ratio, Integer status, String remark) {
        Distributor d = BizException.notNull(distributorMapper.selectById(id), "分销用户不存在");
        if (ratio != null) {
            checkRatio(ratio);
            d.setRatio(ratio);
        }
        if (status != null) {
            BizException.throwIf(status != Distributor.ON && status != Distributor.OFF, "状态不正确");
            d.setStatus(status);
        }
        d.setRemark(trim(remark));
        distributorMapper.update(null, Wrappers.<Distributor>lambdaUpdate()
                .set(Distributor::getRatio, d.getRatio()).set(Distributor::getStatus, d.getStatus())
                .set(Distributor::getRemark, d.getRemark()).eq(Distributor::getId, id));
    }

    public PageResult<DistService.InviteeVO> invitees(Long id, long pageNum, long pageSize) {
        Distributor d = BizException.notNull(distributorMapper.selectById(id), "分销用户不存在");
        return distService.invitees(d.getUserId(), pageNum, pageSize, false);
    }

    public PageResult<DistService.CommissionVO> commissions(Long id, long pageNum, long pageSize) {
        Distributor d = BizException.notNull(distributorMapper.selectById(id), "分销用户不存在");
        return distService.commissions(d.getUserId(), pageNum, pageSize);
    }

    // ==================== 提现 ====================

    public PageResult<WithdrawalVO> withdrawals(WithdrawalQuery q) {
        LambdaQueryWrapper<Withdrawal> w = Wrappers.<Withdrawal>lambdaQuery()
                .eq(q.getStatus() != null, Withdrawal::getStatus, q.getStatus())
                .orderByDesc(Withdrawal::getId);
        if (StringUtils.hasText(q.getKeyword())) {
            List<Long> userIds = userIds(q.getKeyword().trim());
            if (userIds.isEmpty()) {
                w.apply("1 = 0");
            } else {
                w.in(Withdrawal::getDistributorUserId, userIds);
            }
        }
        var page = withdrawalMapper.selectPage(q.toPage(), w);
        Map<Long, AppUser> users = users(page.getRecords().stream().map(Withdrawal::getDistributorUserId).collect(Collectors.toSet()));
        Set<Long> adminIds = page.getRecords().stream().map(Withdrawal::getAdminId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> admins = adminIds.isEmpty() ? Map.of() : adminMapper.selectByIds(adminIds).stream()
                .collect(Collectors.toMap(SysAdmin::getId, a -> a.getNickname() != null ? a.getNickname() : a.getUsername()));
        Map<Long, Long> balances = new java.util.HashMap<>();
        return PageResult.of(page, x -> {
            AppUser u = users.get(x.getDistributorUserId());
            long balance = balances.computeIfAbsent(x.getDistributorUserId(), uid -> distService.totals(uid).balance());
            return new WithdrawalVO(x.getId(), u == null ? null : brief(u), x.getAmount(), x.getMethod(), x.getAccount(),
                    x.getRealName(), x.getQrcodeUrl(), x.getStatus(), x.getAdminId() == null ? null : admins.get(x.getAdminId()),
                    x.getRejectReason(), x.getTransferNote(), balance, x.getCreatedAt(), x.getReviewedAt(), x.getPaidAt());
        });
    }

    public long pendingWithdrawals() {
        return withdrawalMapper.selectCount(Wrappers.<Withdrawal>lambdaQuery().eq(Withdrawal::getStatus, Withdrawal.REVIEWING));
    }

    /** 线下转账后标记已打款 */
    public void markPaid(Long adminId, Long id, String note) {
        tx.executeWithoutResult(s -> {
            Withdrawal w = lockWithdrawal(id);
            BizException.throwIf(w.getStatus() != Withdrawal.REVIEWING, "该申请已经处理过了");
            LocalDateTime now = LocalDateTime.now().withNano(0);
            w.setStatus(Withdrawal.PAID);
            w.setAdminId(adminId);
            w.setTransferNote(trim(note));
            w.setReviewedAt(now);
            w.setPaidAt(now);
            withdrawalMapper.updateById(w);
        });
    }

    /** 拒绝：金额回到余额 */
    public void reject(Long adminId, Long id, String reason) {
        BizException.throwIf(reason == null || reason.isBlank(), "请填写拒绝理由（用户能看到）");
        tx.executeWithoutResult(s -> {
            Withdrawal w = lockWithdrawal(id);
            BizException.throwIf(w.getStatus() != Withdrawal.REVIEWING, "该申请已经处理过了");
            w.setStatus(Withdrawal.REJECTED);
            w.setAdminId(adminId);
            w.setRejectReason(reason.strip());
            w.setReviewedAt(LocalDateTime.now().withNano(0));
            withdrawalMapper.updateById(w);
        });
    }

    /** 这段时间新增的分成（分，按记账时间，不减扣回）：飞书日报用 */
    public long commissionSum(LocalDateTime from, LocalDateTime to) {
        List<Map<String, Object>> rows = commissionMapper.selectMaps(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Commission>()
                .select("COALESCE(SUM(amount), 0) AS v").ge("created_at", from).lt("created_at", to));
        Object v = rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).get("v");
        return v instanceof Number n ? n.longValue() : 0;
    }

    // ==================== 订单详情里的分成 ====================

    public record OrderCommission(Long distributorUserId, String distributorName, String inviteCode, BigDecimal ratio,
                                  int amount, int reversedAmount) {
    }

    /** 订单对应的分成；没有返回 null */
    public OrderCommission ofOrder(Long orderId) {
        Commission c = commissionMapper.selectOne(Wrappers.<Commission>lambdaQuery().eq(Commission::getOrderId, orderId));
        if (c == null) {
            return null;
        }
        AppUser u = userMapper.selectById(c.getDistributorUserId());
        Distributor d = distributorMapper.selectOne(Wrappers.<Distributor>lambdaQuery()
                .eq(Distributor::getUserId, c.getDistributorUserId()));
        return new OrderCommission(c.getDistributorUserId(), DistService.displayName(u), d == null ? null : d.getInviteCode(),
                c.getRatio(), c.getAmount(), c.getReversedAmount());
    }

    // ==================== 工具 ====================

    private Withdrawal lockWithdrawal(Long id) {
        return BizException.notNull(withdrawalMapper.selectOne(Wrappers.<Withdrawal>lambdaQuery()
                .eq(Withdrawal::getId, id).last("FOR UPDATE")), "提现申请不存在");
    }

    private DistributorVO toVO(Distributor d, AppUser u) {
        return new DistributorVO(d.getId(), u == null ? null : brief(u), d.getInviteCode(), d.getRatio(), d.getStatus(),
                d.getRemark(), distService.totals(d.getUserId()), d.getCreatedAt());
    }

    private static void checkRatio(BigDecimal ratio) {
        BizException.throwIf(ratio == null || ratio.signum() <= 0 || ratio.compareTo(BigDecimal.valueOf(100)) > 0
                || ratio.scale() > 2, "分成比例需在 0.01%~100% 之间，最多两位小数");
    }

    private List<Long> userIds(String kw) {
        return userMapper.selectList(Wrappers.<AppUser>lambdaQuery().select(AppUser::getId)
                        .eq(AppUser::getPhone, kw).or().eq(AppUser::getUsername, kw.toLowerCase()))
                .stream().map(AppUser::getId).toList();
    }

    private Map<Long, AppUser> users(Set<Long> ids) {
        Set<Long> nonNull = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        return nonNull.isEmpty() ? Map.of() : userMapper.selectByIds(nonNull).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
    }

    private static UserBrief brief(AppUser u) {
        return new UserBrief(u.getId(), u.getUsername(), u.getPhone(), u.getNickname());
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
        }
        return sb.toString();
    }
}
