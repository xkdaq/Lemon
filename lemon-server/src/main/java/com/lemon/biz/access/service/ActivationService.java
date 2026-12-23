package com.lemon.biz.access.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.access.entity.ActivationCode;
import com.lemon.biz.access.entity.ModuleAccessLog;
import com.lemon.biz.access.entity.UserModuleAccess;
import com.lemon.biz.access.mapper.ActivationCodeMapper;
import com.lemon.biz.access.mapper.ModuleAccessLogMapper;
import com.lemon.biz.access.mapper.UserModuleAccessMapper;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.common.BizException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 激活码兑换、生成，以及后台给用户开通 / 取消模块权限。
 * <p>
 * 到期规则：
 * <ul>
 *   <li>按天数的码：从「现在」和「当前到期时间」里较晚的那个往后加天数（没到期再激活就是顺延）</li>
 *   <li>按固定日期的码：到期时间取「码的到期日」和「当前到期时间」里较晚的那个</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ActivationService {

    /** 激活码字符：去掉容易看错的 0 O 1 I L */
    private static final String CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 12;
    private static final int MAX_FAILS = 10;
    private static final Duration FAIL_WINDOW = Duration.ofHours(1);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ActivationCodeMapper codeMapper;
    private final UserModuleAccessMapper accessMapper;
    private final ModuleAccessLogMapper logMapper;
    private final ExamModuleMapper moduleMapper;
    private final StringRedisTemplate redis;
    private final SysConfigService configService;

    /** 激活结果 */
    /** notice：激活成功但当前小程序没显示这个模块时，提示去哪里用（一般为 null） */
    public record Activated(Long moduleId, String moduleName,
                            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime expireAt, boolean extended,
                            String notice) {

        public Activated withNotice(String n) {
            return new Activated(moduleId, moduleName, expireAt, extended, n);
        }
    }

    // ==================== 用户激活 ====================

    @Transactional(rollbackFor = Exception.class)
    public Activated redeem(Long userId, String rawCode) {
        String failKey = "activate:fail:" + userId;
        String fails = redis.opsForValue().get(failKey);
        BizException.throwIf(fails != null && Integer.parseInt(fails) >= MAX_FAILS, "尝试次数过多，请 1 小时后再试");

        String code = normalize(rawCode);
        ActivationCode c = code.length() < 8 ? null : codeMapper.selectOne(Wrappers.<ActivationCode>lambdaQuery()
                .eq(ActivationCode::getCode, code).last("FOR UPDATE"));
        if (c == null || c.getStatus() == ActivationCode.VOIDED) {
            Long n = redis.opsForValue().increment(failKey);
            if (n != null && n == 1) {
                redis.expire(failKey, FAIL_WINDOW);
            }
            throw new BizException("激活码不存在，请核对后再输入");
        }
        BizException.throwIf(c.getStatus() == ActivationCode.USED,
                userId.equals(c.getUsedBy()) ? "这个激活码你已经用过了" : "这个激活码已经被使用");
        BizException.throwIf(c.getValidityType() == ActivationCode.TYPE_DATE && !c.getExpireAt().isAfter(LocalDateTime.now()),
                "这个激活码已过期");
        ExamModule module = BizException.notNull(moduleMapper.selectById(c.getModuleId()), "激活码对应的模块不存在");

        UserModuleAccess access = lockAccess(userId, c.getModuleId());
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime current = access == null ? null : access.getExpireAt();
        boolean active = current != null && current.isAfter(now);
        LocalDateTime newExpire = extendExpire(current, now, c.getValidityType(), c.getValidDays(), c.getExpireAt());
        saveAccess(access, userId, c.getModuleId(), newExpire);

        c.setStatus(ActivationCode.USED);
        c.setUsedBy(userId);
        c.setUsedAt(now);
        c.setAccessUntil(newExpire);
        codeMapper.updateById(c);
        log(userId, c.getModuleId(), ModuleAccessLog.SOURCE_CODE, c.getId(), null, current, newExpire, null);
        return new Activated(module.getId(), module.getName(), newExpire, active, null);
    }

    /**
     * 激活码和购买共用的到期规则：按天数从「现在」和「当前到期时间」较晚的那个往后加（没到期就是顺延）；
     * 按固定日期取「该日期」和「当前到期时间」里较晚的那个。
     *
     * @param validityType 1 天数 2 固定日期
     * @param dateEnd      validityType=2 时的到期时间（激活码 / 后台开通是某天 23:59:59，购买套餐是某天 0 点）
     */
    public static LocalDateTime extendExpire(LocalDateTime current, LocalDateTime now, int validityType, Integer days,
                                             LocalDateTime dateEnd) {
        boolean active = current != null && current.isAfter(now);
        if (validityType == ActivationCode.TYPE_DAYS) {
            return (active ? current : now).plusDays(days);
        }
        return active && current.isAfter(dateEnd) ? current : dateEnd;
    }

    // ==================== 购买 / 退款 ====================

    /** 购买开通的结果：开通前后的到期时间（开通前可能为空） */
    public record Granted(LocalDateTime before, LocalDateTime after) {
    }

    /** 订单支付成功后开通模块（规则同激活码，见 extendExpire），写权限变更记录 */
    @Transactional(rollbackFor = Exception.class)
    public Granted grantPurchase(Long userId, Long moduleId, Long orderId, int validityType, Integer days,
                                 LocalDate expireDate, String remark) {
        UserModuleAccess access = lockAccess(userId, moduleId);
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime current = access == null ? null : access.getExpireAt();
        // 购买的「到某日」套餐在这一天 0 点到期（和注册赠送一致）
        LocalDateTime dateEnd = expireDate == null ? null : expireDate.atStartOfDay();
        LocalDateTime newExpire = extendExpire(current, now, validityType, days, dateEnd);
        if (!newExpire.equals(current)) {
            saveAccess(access, userId, moduleId, newExpire);
        }
        log(userId, moduleId, ModuleAccessLog.SOURCE_PURCHASE, null, orderId, null, current, newExpire, remark);
        return new Granted(current, newExpire);
    }

    /**
     * 退款成功后收回这笔订单开通的时长：从当前到期时间里减去 granted，不早于现在（已经到期的不再变）。
     *
     * @return 收回后的到期时间
     */
    @Transactional(rollbackFor = Exception.class)
    public LocalDateTime revokeRefund(Long userId, Long moduleId, Long orderId, Duration granted, String remark) {
        UserModuleAccess access = lockAccess(userId, moduleId);
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime current = access == null ? null : access.getExpireAt();
        LocalDateTime newExpire = current;
        if (current != null && current.isAfter(now) && granted != null && !granted.isNegative() && !granted.isZero()) {
            LocalDateTime reduced = current.minus(granted);
            newExpire = reduced.isAfter(now) ? reduced : now;
            saveAccess(access, userId, moduleId, newExpire);
        }
        log(userId, moduleId, ModuleAccessLog.SOURCE_REFUND, null, orderId, null, current, newExpire, remark);
        return newExpire;
    }

    // ==================== 后台：生成 / 作废激活码 ====================

    /**
     * 批量生成激活码
     *
     * @param validDays  validityType=1 时必填
     * @param expireDate validityType=2 时必填，到这一天 23:59:59 为止
     */
    @Transactional(rollbackFor = Exception.class)
    public List<String> generate(Long adminId, Long moduleId, int count, int validityType, Integer validDays,
                                 LocalDate expireDate, String batchName) {
        ExamModule module = BizException.notNull(moduleMapper.selectById(moduleId), "模块不存在");
        BizException.throwIf(module.getFree() != null && module.getFree() == 1, "「" + module.getName() + "」是免费模块，不需要激活码");
        BizException.throwIf(count < 1 || count > 1000, "一次最多生成 1000 个");
        LocalDateTime expireAt = null;
        if (validityType == ActivationCode.TYPE_DAYS) {
            BizException.throwIf(validDays == null || validDays < 1 || validDays > 3650, "有效天数需在 1~3650 之间");
        } else if (validityType == ActivationCode.TYPE_DATE) {
            BizException.throwIf(expireDate == null || !expireDate.isAfter(LocalDate.now().minusDays(1)), "到期日期不能早于今天");
            expireAt = expireDate.atTime(LocalTime.of(23, 59, 59));
            validDays = null;
        } else {
            throw new BizException("有效期类型不正确");
        }
        List<String> codes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ActivationCode c = new ActivationCode();
            c.setModuleId(moduleId);
            c.setBatchName(batchName == null || batchName.isBlank() ? null : batchName.trim());
            c.setValidityType(validityType);
            c.setValidDays(validDays);
            c.setExpireAt(expireAt);
            c.setStatus(ActivationCode.UNUSED);
            c.setCreatedBy(adminId);
            for (int tries = 0; ; tries++) {
                c.setCode(randomCode());
                try {
                    codeMapper.insert(c);
                    break;
                } catch (DuplicateKeyException e) {
                    BizException.throwIf(tries >= 5, "生成激活码失败，请重试");
                    c.setId(null);
                }
            }
            codes.add(c.getCode());
        }
        return codes;
    }

    /** 作废：只能作废还没使用的码 */
    public void voidCode(Long id) {
        ActivationCode c = BizException.notNull(codeMapper.selectById(id), "激活码不存在");
        BizException.throwIf(c.getStatus() != ActivationCode.UNUSED, "只能作废未使用的激活码");
        c.setStatus(ActivationCode.VOIDED);
        codeMapper.updateById(c);
    }

    // ==================== 后台：给用户开通 / 取消 ====================

    /**
     * 开通或延长：days 和 until 二选一。days 从「现在」和「当前到期时间」较晚的那个往后加；until 直接设为该日 23:59:59。
     */
    @Transactional(rollbackFor = Exception.class)
    public LocalDateTime grant(Long adminId, Long userId, Long moduleId, Integer days, LocalDate until, String remark) {
        BizException.notNull(moduleMapper.selectById(moduleId), "模块不存在");
        BizException.throwIf((days == null) == (until == null), "请填写延长天数或到期日期（二选一）");
        UserModuleAccess access = lockAccess(userId, moduleId);
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime current = access == null ? null : access.getExpireAt();
        LocalDateTime newExpire;
        if (days != null) {
            BizException.throwIf(days < 1 || days > 3650, "天数需在 1~3650 之间");
            newExpire = (current != null && current.isAfter(now) ? current : now).plusDays(days);
        } else {
            BizException.throwIf(until.isBefore(LocalDate.now()), "到期日期不能早于今天");
            newExpire = until.atTime(LocalTime.of(23, 59, 59));
        }
        saveAccess(access, userId, moduleId, newExpire);
        log(userId, moduleId, ModuleAccessLog.SOURCE_ADMIN_GRANT, null, adminId, current, newExpire, remark);
        return newExpire;
    }

    /** 取消：立即到期 */
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long adminId, Long userId, Long moduleId, String remark) {
        UserModuleAccess access = lockAccess(userId, moduleId);
        LocalDateTime now = LocalDateTime.now().withNano(0);
        BizException.throwIf(access == null || !access.getExpireAt().isAfter(now), "该用户的这个模块本来就没有激活");
        LocalDateTime before = access.getExpireAt();
        saveAccess(access, userId, moduleId, now);
        log(userId, moduleId, ModuleAccessLog.SOURCE_ADMIN_REVOKE, null, adminId, before, now, remark);
    }

    // ==================== 恢复老系统错题赠送 ====================

    /** 恢复老系统错题的用户赠送的模块和到期时间（老系统的班级有效期到 2027-01-01） */
    public static final List<String> LEGACY_MODULES = List.of("政治", "教育学");
    public static final LocalDateTime LEGACY_UNTIL = LocalDateTime.of(2027, 1, 1, 23, 59, 59);

    /**
     * 恢复老系统错题后赠送「政治」「教育学」到 2027-01-01 当天结束；已有更晚的到期时间不变。
     *
     * @return 这次开通 / 延长了的模块名
     */
    @Transactional(rollbackFor = Exception.class)
    public List<String> grantLegacy(Long userId) {
        List<String> granted = new ArrayList<>();
        if (!LEGACY_UNTIL.isAfter(LocalDateTime.now())) {
            return granted;
        }
        for (ExamModule m : moduleMapper.selectList(Wrappers.<ExamModule>lambdaQuery().in(ExamModule::getName, LEGACY_MODULES))) {
            UserModuleAccess access = lockAccess(userId, m.getId());
            LocalDateTime current = access == null ? null : access.getExpireAt();
            if (current != null && !current.isBefore(LEGACY_UNTIL)) {
                continue;
            }
            saveAccess(access, userId, m.getId(), LEGACY_UNTIL);
            log(userId, m.getId(), ModuleAccessLog.SOURCE_LEGACY, null, null, current, LEGACY_UNTIL, "恢复老系统错题赠送");
            granted.add(m.getName());
        }
        return granted;
    }

    // ==================== 新用户注册赠送 ====================

    /** 新用户注册赠送的到期日期（系统参数，yyyy-MM-dd，在这一天 00:00:00 到期；留空 = 不赠送） */
    public static final String REGISTER_GIFT_UNTIL = "app.register_gift_until";
    /** 新用户注册赠送的模块（系统参数，模块名称用逗号分隔；留空 = 全部模块） */
    public static final String REGISTER_GIFT_MODULES = "app.register_gift_modules";
    private static final String DEFAULT_REGISTER_GIFT_UNTIL = "2027-01-01";

    /** 新用户注册后把系统参数里的模块赠送到固定日期 00:00:00；日期已过或已有更晚的到期时间就不变 */
    @Transactional(rollbackFor = Exception.class)
    public void grantRegister(Long userId) {
        String date = configService.getString(REGISTER_GIFT_UNTIL, "");
        if (date.isBlank()) {
            return;
        }
        LocalDateTime until;
        try {
            until = LocalDate.parse(date.trim()).atStartOfDay();
        } catch (java.time.format.DateTimeParseException e) {
            until = LocalDate.parse(DEFAULT_REGISTER_GIFT_UNTIL).atStartOfDay();
        }
        if (!until.isAfter(LocalDateTime.now())) {
            return;
        }
        for (ExamModule m : moduleMapper.selectList(registerGiftModulesQuery())) {
            UserModuleAccess access = lockAccess(userId, m.getId());
            LocalDateTime current = access == null ? null : access.getExpireAt();
            if (current != null && !current.isBefore(until)) {
                continue;
            }
            saveAccess(access, userId, m.getId(), until);
            log(userId, m.getId(), ModuleAccessLog.SOURCE_REGISTER, null, null, current, until, "新用户注册赠送");
        }
    }

    /**
     * 注册赠送的模块：系统参数里按名称列出（中英文逗号、顿号、空格都可分隔），留空表示全部模块，
     * 但不含「仅开通的用户可见」的模块（送了就人人都能看到了；真要送就在系统参数里写上名称）
     */
    private com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ExamModule> registerGiftModulesQuery() {
        List<String> names = java.util.Arrays.stream(configService.getString(REGISTER_GIFT_MODULES, "").split("[,，、\\s]+"))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        return names.isEmpty() ? Wrappers.<ExamModule>lambdaQuery().ne(ExamModule::getGrantOnly, 1)
                : Wrappers.<ExamModule>lambdaQuery().in(ExamModule::getName, names);
    }

    // ==================== 工具 ====================

    /** 去掉空格、横线等分隔符，字母统一大写 */
    public static String normalize(String raw) {
        return raw == null ? "" : raw.replaceAll("[^0-9A-Za-z]", "").toUpperCase(Locale.ROOT);
    }

    /** 展示格式：XXXX-XXXX-XXXX */
    public static String format(String code) {
        return code == null ? null : code.replaceAll("(.{4})(?!$)", "$1-");
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
        }
        return sb.toString();
    }

    private UserModuleAccess lockAccess(Long userId, Long moduleId) {
        return accessMapper.selectOne(Wrappers.<UserModuleAccess>lambdaQuery()
                .eq(UserModuleAccess::getUserId, userId).eq(UserModuleAccess::getModuleId, moduleId).last("FOR UPDATE"));
    }

    private void saveAccess(UserModuleAccess access, Long userId, Long moduleId, LocalDateTime expireAt) {
        if (access == null) {
            UserModuleAccess a = new UserModuleAccess();
            a.setUserId(userId);
            a.setModuleId(moduleId);
            a.setExpireAt(expireAt);
            accessMapper.insert(a);
        } else {
            access.setExpireAt(expireAt);
            accessMapper.updateById(access);
        }
    }

    private void log(Long userId, Long moduleId, int source, Long codeId, Long adminId,
                     LocalDateTime before, LocalDateTime after, String remark) {
        log(userId, moduleId, source, codeId, null, adminId, before, after, remark);
    }

    private void log(Long userId, Long moduleId, int source, Long codeId, Long orderId, Long adminId,
                     LocalDateTime before, LocalDateTime after, String remark) {
        ModuleAccessLog l = new ModuleAccessLog();
        l.setUserId(userId);
        l.setModuleId(moduleId);
        l.setSource(source);
        l.setCodeId(codeId);
        l.setOrderId(orderId);
        l.setAdminId(adminId);
        l.setBeforeExpire(before);
        l.setAfterExpire(after);
        l.setRemark(remark == null || remark.isBlank() ? null : remark.trim());
        logMapper.insert(l);
    }
}
