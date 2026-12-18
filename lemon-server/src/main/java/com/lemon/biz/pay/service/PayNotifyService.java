package com.lemon.biz.pay.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.access.service.ActivationService;
import com.lemon.biz.dist.entity.Commission;
import com.lemon.biz.dist.service.DistService;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.notify.FeishuNotifier;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 付款通知：订单支付成功（发货）后推送一张卡片到飞书群，带下单的小程序、用户、套餐、实付、有效期、分销分成和今日累计。
 * 接了多个小程序时，标题后面也带上小程序名称。
 * <p>
 * 由系统参数 notify.pay_order 控制（1 推送 / 0 不推送，默认推送）；没配置飞书 webhook 时不发。
 * 只在订单第一次变成已支付时发，重复推送、补单查询不会重复发。发送失败不影响发货。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayNotifyService {

    public static final String SWITCH = "notify.pay_order";

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final FeishuNotifier notifier;
    private final SysConfigService configService;
    private final PayOrderMapper orderMapper;
    private final AppUserMapper userMapper;
    private final MiniAppService miniApps;

    /** 今日（同一环境）已支付的单数和实付合计，含之后退款的 */
    record Today(long count, long amount) {
    }

    /** 发货成功后调用（事务已提交） */
    public void onPaid(Long orderId, ActivationService.Granted granted, Commission commission) {
        try {
            if (!notifier.configured() || !"1".equals(configService.getString(SWITCH, "1").trim())) {
                return;
            }
            PayOrder o = orderMapper.selectById(orderId);
            if (o == null) {
                return;
            }
            AppUser buyer = userMapper.selectById(o.getUserId());
            AppUser inviter = commission == null ? null : userMapper.selectById(commission.getDistributorUserId());
            String app = appLabel(o);
            boolean many = miniApps.minis().size() > 1;
            notifier.send(FeishuNotifier.Level.OK, title(o, many ? app : null),
                    content(o, buyer, granted, commission, inviter, today(o), app));
        } catch (Exception e) {
            log.warn("付款通知发送失败 order={}: {}", orderId, e.getMessage());
        }
    }

    /** 下单的小程序：后台「小程序管理」里的名称；没记 AppID 的老订单按默认小程序 */
    private String appLabel(PayOrder o) {
        MiniApp a = miniApps.forOrder(o);
        return a.getId() == null ? "未添加的小程序（" + MiniApp.trim(o.getAppid()) + "）" : a.getName();
    }

    private Today today(PayOrder o) {
        LocalDateTime start = LocalDate.now(ZONE).atStartOfDay();
        List<Map<String, Object>> rows = orderMapper.selectMaps(Wrappers.<PayOrder>query()
                .select("COUNT(*) AS cnt", "COALESCE(SUM(paid_amount), 0) AS amt")
                .ge("paid_at", start)
                .eq("env", o.getEnv()));
        Map<String, Object> m = rows.isEmpty() || rows.get(0) == null ? Map.of() : rows.get(0);
        return new Today(num(m.get("cnt")), num(m.get("amt")));
    }

    private static long num(Object v) {
        return v instanceof Number n ? n.longValue() : 0;
    }

    static String title(PayOrder o) {
        return title(o, null);
    }

    /** app 不为空时标题后面带上小程序名称 */
    static String title(PayOrder o, String app) {
        String prefix = Objects.equals(o.getEnv(), 1) ? "【沙箱】" : "";
        String suffix = app == null || app.isBlank() ? "" : " · " + app;
        return prefix + "新订单：" + o.getPlanName() + " " + yuan(paid(o)) + " 元" + suffix;
    }

    static String content(PayOrder o, AppUser buyer, ActivationService.Granted g, Commission c, AppUser inviter, Today today) {
        return content(o, buyer, g, c, inviter, today, null);
    }

    static String content(PayOrder o, AppUser buyer, ActivationService.Granted g, Commission c, AppUser inviter, Today today,
                          String app) {
        StringBuilder sb = new StringBuilder();
        if (app != null && !app.isBlank()) {
            sb.append("**小程序**：").append(app).append('\n');
        }
        sb.append("**套餐**：").append(o.getPlanName()).append('\n');
        sb.append("**实付**：").append(yuan(paid(o))).append(" 元（").append(channel(o.getPayChannel()))
                .append(" · ").append(platform(o.getPlatform())).append("）\n");
        sb.append("**用户**：").append(user(buyer, o.getUserId())).append('\n');
        if (g != null && g.after() != null) {
            sb.append("**有效期**：").append(validity(g, o.getPaidAt())).append('\n');
        }
        if (c != null) {
            sb.append("**分销**：邀请人 ").append(user(inviter, c.getDistributorUserId()))
                    .append("，分成 ").append(yuan(c.getAmount())).append(" 元（")
                    .append(c.getRatio().stripTrailingZeros().toPlainString()).append("%）\n");
        } else if (buyer != null && buyer.getInviterId() != null) {
            sb.append("**分销**：有邀请人（ID ").append(buyer.getInviterId()).append("），但没有分成（已停用或比例为 0）\n");
        }
        sb.append("**订单号**：").append(o.getOrderNo()).append('\n');
        sb.append("**今日**：第 ").append(today.count()).append(" 单，合计 ").append(yuan(today.amount())).append(" 元");
        return sb.toString();
    }

    private static int paid(PayOrder o) {
        return o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
    }

    private static String user(AppUser u, Long id) {
        if (u == null) {
            return "ID " + id;
        }
        String phone = u.getPhone() == null || u.getPhone().isBlank() ? "" : DistService.maskPhone(u.getPhone()) + "，";
        return DistService.displayName(u) + "（" + phone + "ID " + u.getId() + "）";
    }

    private static String validity(ActivationService.Granted g, LocalDateTime paidAt) {
        String after = g.after().format(TIME);
        LocalDateTime now = paidAt != null ? paidAt : LocalDateTime.now(ZONE);
        if (g.before() == null || !g.before().isAfter(now)) {
            return "开通到 " + after;
        }
        if (!g.after().isAfter(g.before())) {
            return "原有效期 " + g.before().format(TIME) + " 已晚于套餐，**没有延长**";
        }
        return "续费 " + g.before().format(TIME) + " → " + after;
    }

    private static String channel(Integer ch) {
        if (ch == null) {
            return "未知渠道";
        }
        return ch == PayOrder.CHANNEL_APPLE ? "苹果支付" : "微信支付";
    }

    private static String platform(String p) {
        if (p == null || p.isBlank()) {
            return "未知设备";
        }
        return switch (p) {
            case "android" -> "安卓";
            case "ios" -> "iPhone";
            case "devtools" -> "开发者工具";
            case "windows", "mac" -> "电脑";
            default -> p;
        };
    }

    static String yuan(long fen) {
        return BigDecimal.valueOf(fen, 2).toPlainString();
    }
}
