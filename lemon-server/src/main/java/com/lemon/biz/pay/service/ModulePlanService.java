package com.lemon.biz.pay.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.access.entity.UserModuleAccess;
import com.lemon.biz.access.mapper.UserModuleAccessMapper;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.pay.entity.ModulePlan;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.mapper.ModulePlanMapper;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.common.BizException;
import com.lemon.common.Status;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 模块套餐：后台配置每个模块能不能买、卖哪些套餐；用户端展示可买的套餐。
 * <p>
 * 能买 = 模块上架、非免费、开了购买（module.pay_enabled）、至少一个上架套餐。
 * 每个套餐对应微信后台「道具配置」里的一个道具，价格必须和道具一致（微信下单时会校验）。
 */
@Service
@RequiredArgsConstructor
public class ModulePlanService {

    /** iOS（苹果支付）最低 1 元，统一要求所有套餐不低于 1 元 */
    public static final int MIN_PRICE = 100;
    public static final int MAX_PRICE = 100_000;
    /** 「到某日」套餐在用户现有有效期上至少要延长这么多天才显示（避免花钱只多一两天） */
    public static final int MIN_EXTEND_DAYS = 7;

    private final ModulePlanMapper planMapper;
    private final ExamModuleMapper moduleMapper;
    private final PayOrderMapper orderMapper;
    private final UserModuleAccessMapper accessMapper;
    private final com.lemon.biz.miniapp.service.MiniAppService miniApps;

    public record PlanSave(
            @NotBlank(message = "请填写套餐名称") @Size(max = 32) String name,
            /** 价格（分） */
            @NotNull(message = "请填写价格") Integer price,
            /** 1 购买后有效 N 天 2 到固定日期为止 */
            @NotNull Integer validityType,
            Integer validDays,
            LocalDate expireDate,
            @NotBlank(message = "请填写微信道具 ID") @Size(max = 64) String wxProductId,
            @Min(0) @Max(1) Integer status,
            Integer sort) {
    }

    /** 后台列表：带已售数（已支付过的订单，含后来退款的） */
    public record AdminPlanVO(Long id, Long moduleId, String name, int price, int validityType, Integer validDays,
                              @JsonFormat(pattern = "yyyy-MM-dd") LocalDate expireDate, String wxProductId,
                              int status, int sort, long soldCount, boolean expired) {
    }

    public record AdminPlans(Long moduleId, String moduleName, boolean free, boolean payEnabled, List<AdminPlanVO> plans) {
    }

    /** 用户端套餐：expireAfterBuy = 现在买的话到期时间；available = false 时 reason 说明为什么不能买 */
    public record AppPlanVO(Long id, String name, int price, int validityType, Integer validDays,
                            @JsonFormat(pattern = "yyyy-MM-dd") LocalDate expireDate,
                            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime expireAfterBuy,
                            boolean available, String reason) {
    }

    public record AppPlans(Long moduleId, String moduleName, boolean buyable,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime currentExpire,
                           boolean active, List<AppPlanVO> plans) {
    }

    // ==================== 后台 ====================

    public AdminPlans adminPlans(Long moduleId) {
        ExamModule m = BizException.notNull(moduleMapper.selectById(moduleId), "模块不存在");
        List<ModulePlan> plans = planMapper.selectList(Wrappers.<ModulePlan>lambdaQuery()
                .eq(ModulePlan::getModuleId, moduleId).orderByAsc(ModulePlan::getSort).orderByAsc(ModulePlan::getId));
        Map<Long, Long> sold = plans.isEmpty() ? Map.of() : orderMapper.selectList(Wrappers.<PayOrder>lambdaQuery()
                        .select(PayOrder::getPlanId)
                        .in(PayOrder::getPlanId, plans.stream().map(ModulePlan::getId).toList())
                        .in(PayOrder::getStatus, PayOrder.PAID, PayOrder.REFUNDING, PayOrder.REFUNDED))
                .stream().collect(Collectors.groupingBy(PayOrder::getPlanId, Collectors.counting()));
        LocalDate today = LocalDate.now();
        return new AdminPlans(m.getId(), m.getName(), isFree(m), m.getPayEnabled() != null && m.getPayEnabled() == 1,
                plans.stream().map(p -> new AdminPlanVO(p.getId(), p.getModuleId(), p.getName(), p.getPrice(),
                        p.getValidityType(), p.getValidDays(), p.getExpireDate(), p.getWxProductId(), p.getStatus(),
                        p.getSort(), sold.getOrDefault(p.getId(), 0L),
                        p.getValidityType() == ModulePlan.TYPE_DATE && !p.getExpireDate().isAfter(today))).toList());
    }

    public Long create(Long moduleId, PlanSave req) {
        BizException.notNull(moduleMapper.selectById(moduleId), "模块不存在");
        ModulePlan p = new ModulePlan();
        p.setModuleId(moduleId);
        copy(req, p);
        if (req.sort() == null) {
            Long count = planMapper.selectCount(Wrappers.<ModulePlan>lambdaQuery().eq(ModulePlan::getModuleId, moduleId));
            p.setSort(count.intValue() + 1);
        }
        planMapper.insert(p);
        return p.getId();
    }

    public void update(Long id, PlanSave req) {
        ModulePlan p = BizException.notNull(planMapper.selectById(id), "套餐不存在");
        copy(req, p);
        planMapper.updateById(p);
    }

    /** 逻辑删除：已有订单保留套餐快照，不受影响 */
    public void delete(Long id) {
        BizException.notNull(planMapper.selectById(id), "套餐不存在");
        planMapper.deleteById(id);
    }

    public void setPayEnabled(Long moduleId, boolean enabled) {
        ExamModule m = BizException.notNull(moduleMapper.selectById(moduleId), "模块不存在");
        if (enabled) {
            BizException.throwIf(isFree(m), "「" + m.getName() + "」是免费模块，不需要购买");
            BizException.throwIf(!planMapper.exists(onSale(moduleId)), "请先添加并上架至少一个套餐");
        }
        // 不能用 updateById(部分字段)：icon 是 ALWAYS 更新策略，会被清空
        moduleMapper.update(null, Wrappers.<ExamModule>lambdaUpdate()
                .set(ExamModule::getPayEnabled, enabled ? 1 : 0).eq(ExamModule::getId, moduleId));
    }

    private static void copy(PlanSave req, ModulePlan p) {
        BizException.throwIf(req.price() < MIN_PRICE || req.price() > MAX_PRICE, "价格需在 1~1000 元之间（苹果支付最低 1 元）");
        String productId = req.wxProductId().trim();
        BizException.throwIf(!productId.matches("^[0-9A-Za-z_\\-.]{1,64}$"), "微信道具 ID 只能包含字母、数字、下划线、横线和点");
        p.setName(req.name().strip());
        p.setPrice(req.price());
        p.setWxProductId(productId);
        if (req.validityType() == ModulePlan.TYPE_DAYS) {
            BizException.throwIf(req.validDays() == null || req.validDays() < 1 || req.validDays() > 3650, "有效天数需在 1~3650 之间");
            p.setValidDays(req.validDays());
            p.setExpireDate(null);
        } else if (req.validityType() == ModulePlan.TYPE_DATE) {
            BizException.throwIf(req.expireDate() == null || !req.expireDate().isAfter(LocalDate.now()), "到期日期要晚于今天（在这一天 0 点到期）");
            p.setExpireDate(req.expireDate());
            p.setValidDays(null);
        } else {
            throw new BizException("有效期类型不正确");
        }
        p.setValidityType(req.validityType());
        p.setStatus(Objects.requireNonNullElse(req.status(), Status.ON));
        if (req.sort() != null) {
            p.setSort(req.sort());
        } else if (p.getSort() == null) {
            p.setSort(0);
        }
    }

    // ==================== 用户端 ====================

    /** 能买的模块 id（/access 标记 buyable 用）；当前小程序没显示的模块不能买 */
    public Set<Long> buyableModuleIds() {
        Set<Long> filter = miniApps.moduleFilter();
        Set<Long> enabled = moduleMapper.selectList(Wrappers.<ExamModule>lambdaQuery().select(ExamModule::getId, ExamModule::getFree)
                        .eq(ExamModule::getPayEnabled, 1).eq(ExamModule::getStatus, Status.ON)
                        .in(filter != null, ExamModule::getId, filter))
                .stream().filter(m -> !isFree(m)).map(ExamModule::getId).collect(Collectors.toSet());
        if (enabled.isEmpty()) {
            return Set.of();
        }
        LocalDate today = LocalDate.now();
        return planMapper.selectList(Wrappers.<ModulePlan>lambdaQuery().in(ModulePlan::getModuleId, enabled)
                        .eq(ModulePlan::getStatus, Status.ON))
                .stream().filter(p -> !expired(p, today)).map(ModulePlan::getModuleId).collect(Collectors.toSet());
    }

    /** 用户端某模块的套餐（userId 可为空：没登录时不算到期时间） */
    public AppPlans appPlans(Long moduleId, Long userId) {
        ExamModule m = BizException.notNull(moduleMapper.selectById(moduleId), "模块不存在");
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime current = currentExpire(userId, moduleId);
        boolean active = isFree(m) || (current != null && current.isAfter(now));
        boolean moduleBuyable = !isFree(m) && m.getStatus() == Status.ON && m.getPayEnabled() != null && m.getPayEnabled() == 1
                && miniApps.visible(m.getId());
        List<AppPlanVO> plans = !moduleBuyable ? List.of() : planMapper.selectList(onSale(moduleId)
                        .orderByAsc(ModulePlan::getSort).orderByAsc(ModulePlan::getId))
                .stream().filter(p -> !expired(p, now.toLocalDate()))
                .map(p -> toApp(p, current, now)).toList();
        return new AppPlans(m.getId(), m.getName(), !plans.isEmpty(), current, active, plans);
    }

    /** 下单前检查：套餐上架、模块能买、固定日期套餐不能比现有到期时间早 */
    public ModulePlan checkBuyable(Long planId, Long userId) {
        ModulePlan p = planMapper.selectById(planId);
        BizException.throwIf(p == null || p.getStatus() != Status.ON, "该套餐已下架，请重新选择");
        ExamModule m = BizException.notNull(moduleMapper.selectById(p.getModuleId()), "模块不存在");
        BizException.throwIf(isFree(m), "「" + m.getName() + "」是免费模块，不需要购买");
        BizException.throwIf(m.getStatus() != Status.ON || m.getPayEnabled() == null || m.getPayEnabled() != 1
                        || !miniApps.visible(m.getId()), "「" + m.getName() + "」暂不支持购买");
        LocalDateTime now = LocalDateTime.now().withNano(0);
        BizException.throwIf(expired(p, now.toLocalDate()), "该套餐已过期，请重新选择");
        AppPlanVO vo = toApp(p, currentExpire(userId, p.getModuleId()), now);
        BizException.throwIf(!vo.available(), vo.reason());
        return p;
    }

    private AppPlanVO toApp(ModulePlan p, LocalDateTime current, LocalDateTime now) {
        // 「到某日」在这一天 0 点到期（和注册赠送一致）
        LocalDateTime dateEnd = p.getExpireDate() == null ? null : p.getExpireDate().atStartOfDay();
        LocalDateTime after = com.lemon.biz.access.service.ActivationService.extendExpire(current, now, p.getValidityType(),
                p.getValidDays(), dateEnd);
        String reason = unavailableReason(p.getValidityType(), current, now, after);
        return new AppPlanVO(p.getId(), p.getName(), p.getPrice(), p.getValidityType(), p.getValidDays(), p.getExpireDate(),
                after, reason == null, reason);
    }

    /**
     * 套餐对这个用户能不能买：「到某日」套餐在用户还有效时，买了要能延长至少 MIN_EXTEND_DAYS 天
     * （到期日不晚于现有有效期 = 白买，比如注册赠送和套餐都到 1 月 1 日 0 点；只多几天 = 不值得）。
     * 「N 天」套餐买多少天就加多少天，总是能买；没开通 / 已过期的用户也总是能买。
     *
     * @return 不能买的原因，能买返回 null
     */
    static String unavailableReason(int validityType, LocalDateTime current, LocalDateTime now, LocalDateTime after) {
        if (validityType != ModulePlan.TYPE_DATE || current == null || !current.isAfter(now)) {
            return null;
        }
        if (!after.isAfter(current)) {
            return "你的有效期到 " + current.toLocalDate() + "，已晚于该套餐的到期日，无需购买";
        }
        if (after.isBefore(current.plusDays(MIN_EXTEND_DAYS))) {
            return "你的有效期到 " + current.toLocalDate() + "，买这个套餐只能延长不到 " + MIN_EXTEND_DAYS + " 天，无需购买";
        }
        return null;
    }

    private LocalDateTime currentExpire(Long userId, Long moduleId) {
        if (userId == null) {
            return null;
        }
        UserModuleAccess a = accessMapper.selectOne(Wrappers.<UserModuleAccess>lambdaQuery()
                .eq(UserModuleAccess::getUserId, userId).eq(UserModuleAccess::getModuleId, moduleId));
        return a == null ? null : a.getExpireAt();
    }

    private static com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ModulePlan> onSale(Long moduleId) {
        return Wrappers.<ModulePlan>lambdaQuery().eq(ModulePlan::getModuleId, moduleId).eq(ModulePlan::getStatus, Status.ON);
    }

    private static boolean expired(ModulePlan p, LocalDate today) {
        // 0 点到期：到期日当天起就不能再买
        return p.getValidityType() == ModulePlan.TYPE_DATE && p.getExpireDate() != null && !p.getExpireDate().isAfter(today);
    }

    private static boolean isFree(ExamModule m) {
        return m.getFree() != null && m.getFree() == 1;
    }
}
