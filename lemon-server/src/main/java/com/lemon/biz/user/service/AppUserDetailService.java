package com.lemon.biz.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.dist.entity.Distributor;
import com.lemon.biz.dist.mapper.DistributorMapper;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.entity.UserWxBind;
import com.lemon.biz.miniapp.mapper.MiniAppMapper;
import com.lemon.biz.miniapp.mapper.UserWxBindMapper;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.note.entity.QuestionNote;
import com.lemon.biz.note.mapper.QuestionNoteMapper;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.pay.service.AppOrderService;
import com.lemon.biz.stats.mapper.StatsMapper;
import com.lemon.biz.stats.service.OnlineTime;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.login.AppLoginLog;
import com.lemon.biz.user.mapper.AppLoginLogMapper;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.common.BizException;
import com.lemon.common.PageResult;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** 管理端：用户详情（基本信息、学习、在线时长、登录记录、订单） */
@Service
@RequiredArgsConstructor
public class AppUserDetailService {

    /** 详情里的每日在线时长看最近多少天 */
    static final int ONLINE_DAYS = 30;

    private final AppUserMapper userMapper;
    private final UserWxBindMapper bindMapper;
    private final MiniAppMapper appMapper;
    private final MiniAppService miniApps;
    private final DistributorMapper distributorMapper;
    private final QuestionNoteMapper noteMapper;
    private final StatsMapper statsMapper;
    private final PayOrderMapper orderMapper;
    private final ExamModuleMapper moduleMapper;
    private final AppLoginLogMapper loginMapper;
    private final UserStatsService statsService;
    private final StringRedisTemplate redis;

    public record UserBrief(Long id, String username, String nickname, String phone) {
    }

    public record WxBindVO(Long appId, String appName,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime boundAt) {
    }

    /** distributor：是不是分销用户；inviteeCount：他邀请注册的人数 */
    public record DistVO(boolean distributor, Integer status, String inviteCode, long inviteeCount) {
    }

    public record StudyVO(long answerTotal, long questionTotal, int accuracy, int streakDays, long todayCount,
                          long wrongCount, long favoriteCount, long noteCount, long activeDays, LocalDate lastActiveDay) {
    }

    public record DayOnline(LocalDate date, long seconds) {
    }

    /** 在线秒数：今天、近 7 天、近 30 天（都含今天）、累计；days 是最近 30 天每天（没活跃的天为 0） */
    public record OnlineVO(long today, long last7, long last30, long total, List<DayOnline> days) {
    }

    /** 已付款订单数、实付合计、退款合计（分） */
    public record OrderSumVO(long paidCount, long paidAmount, long refundAmount) {
    }

    public record UserDetail(AppUser user, UserBrief inviter, DistVO dist, List<WxBindVO> wxBinds, StudyVO study,
                             OnlineVO online, OrderSumVO orders, long loginCount) {
    }

    public record LoginVO(Long id, @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                          Long appId, String appName, String method, String ip, String platform, String os,
                          String device, String client, String userAgent) {
    }

    public record OrderVO(Long id, String orderNo, String moduleName, String planName, int amount, Integer paidAmount,
                          Integer refundAmount, int status, String statusText, Integer payChannel, String appName,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime paidAt) {
    }

    public UserDetail detail(Long id) {
        AppUser user = BizException.notNull(userMapper.selectById(id), "用户不存在");
        user.setHasPassword(user.getPassword() != null);

        UserBrief inviter = null;
        if (user.getInviterId() != null) {
            AppUser i = userMapper.selectById(user.getInviterId());
            inviter = i == null ? new UserBrief(user.getInviterId(), null, null, null)
                    : new UserBrief(i.getId(), i.getUsername(), i.getNickname(), i.getPhone());
        }

        Distributor d = distributorMapper.selectOne(Wrappers.<Distributor>lambdaQuery()
                .eq(Distributor::getUserId, id).last("LIMIT 1"));
        long invitees = userMapper.selectCount(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getInviterId, id));
        DistVO dist = new DistVO(d != null, d == null ? null : d.getStatus(), d == null ? null : d.getInviteCode(), invitees);

        Map<String, MiniApp> appsByAppid = new HashMap<>();
        for (MiniApp a : appMapper.selectList(null)) {
            if (a.getAppid() != null) {
                appsByAppid.put(MiniApp.trim(a.getAppid()), a);
            }
        }
        List<WxBindVO> binds = bindMapper.selectList(Wrappers.<UserWxBind>lambdaQuery()
                        .eq(UserWxBind::getUserId, id).orderByAsc(UserWxBind::getId)).stream()
                .map(b -> {
                    MiniApp a = appsByAppid.get(MiniApp.trim(b.getAppid()));
                    return new WxBindVO(a == null ? null : a.getId(), a == null ? b.getAppid() : a.getName(), b.getCreatedAt());
                }).toList();

        UserStatsService.Stats s = statsService.getAll(id);
        StatsMapper.UserActive active = statsMapper.userActive(id);
        long notes = noteMapper.selectCount(Wrappers.<QuestionNote>lambdaQuery().eq(QuestionNote::getUserId, id));
        StudyVO study = new StudyVO(s.answerTotal(), s.questionTotal(), s.accuracy(), s.streakDays(), s.todayCount(),
                s.wrongCount(), s.favoriteCount(), notes, active == null ? 0 : active.getDays(),
                active == null ? null : active.getLastDay());

        OnlineVO online = online(id, active == null ? 0 : active.getOnlineTotal());

        long paidCount = 0;
        long paidAmount = 0;
        long refundAmount = 0;
        for (PayOrder o : orderMapper.selectList(Wrappers.<PayOrder>lambdaQuery().eq(PayOrder::getUserId, id)
                .in(PayOrder::getStatus, PayOrder.PAID, PayOrder.REFUNDING, PayOrder.REFUNDED))) {
            paidCount++;
            paidAmount += o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
            refundAmount += o.getRefundAmount() == null ? 0 : o.getRefundAmount();
        }
        long logins = loginMapper.selectCount(Wrappers.<AppLoginLog>lambdaQuery().eq(AppLoginLog::getUserId, id));
        return new UserDetail(user, inviter, dist, binds, study, online,
                new OrderSumVO(paidCount, paidAmount, refundAmount), logins);
    }

    /** 库里每天的在线秒数 + Redis 里今天还没写库的部分 */
    private OnlineVO online(Long userId, long dbTotal) {
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(ONLINE_DAYS - 1);
        Map<LocalDate, Long> byDay = new HashMap<>();
        for (StatsMapper.OnlineDay d : statsMapper.onlineDays(userId, from)) {
            byDay.put(d.getActiveDate(), d.getOnlineSeconds());
        }
        long unsaved = unsavedSeconds(userId, today);
        byDay.merge(today, unsaved, Long::sum);
        List<DayOnline> days = new ArrayList<>(ONLINE_DAYS);
        long last7 = 0;
        long last30 = 0;
        for (int i = ONLINE_DAYS - 1; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            long sec = byDay.getOrDefault(day, 0L);
            days.add(new DayOnline(day, sec));
            last30 += sec;
            if (i < 7) {
                last7 += sec;
            }
        }
        return new OnlineVO(byDay.getOrDefault(today, 0L), last7, last30, dbTotal + unsaved, days);
    }

    private long unsavedSeconds(Long userId, LocalDate day) {
        long ms = 0;
        for (String key : List.of(OnlineTime.pendingKey(day), OnlineTime.pendingKey(day) + ":flushing")) {
            Object v = redis.opsForHash().get(key, String.valueOf(userId));
            if (v != null) {
                try {
                    ms += Long.parseLong(v.toString());
                } catch (NumberFormatException ignored) {
                    // 忽略
                }
            }
        }
        return ms / 1000;
    }

    public PageResult<LoginVO> logins(Long userId, long pageNum, long pageSize) {
        Page<AppLoginLog> page = loginMapper.selectPage(new Page<>(pageNum, Math.min(pageSize, 100)),
                Wrappers.<AppLoginLog>lambdaQuery().eq(AppLoginLog::getUserId, userId).orderByDesc(AppLoginLog::getId));
        Map<Long, String> names = appNames();
        return PageResult.of(page, l -> new LoginVO(l.getId(), l.getCreatedAt(), l.getAppId(),
                l.getAppId() == null ? null : names.getOrDefault(l.getAppId(), "#" + l.getAppId()),
                AppLoginLog.methodText(l.getMethod()), l.getIp(), l.getPlatform(), l.getOs(), l.getDevice(),
                l.getClient(), l.getUserAgent()));
    }

    /** 最近 50 笔订单（含已关闭的） */
    public List<OrderVO> orders(Long userId) {
        List<PayOrder> list = orderMapper.selectList(Wrappers.<PayOrder>lambdaQuery().eq(PayOrder::getUserId, userId)
                .orderByDesc(PayOrder::getId).last("LIMIT 50"));
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, String> modules = moduleMapper.selectList(null).stream()
                .collect(Collectors.toMap(ExamModule::getId, ExamModule::getName, (a, b) -> a));
        Map<String, String> appNames = new HashMap<>();
        return list.stream().map(o -> {
            String appName = appNames.computeIfAbsent(Objects.toString(o.getAppid(), ""), k -> {
                MiniApp a = miniApps.forOrder(o);
                return a == null ? "" : a.getName();
            });
            return new OrderVO(o.getId(), o.getOrderNo(), modules.get(o.getModuleId()), o.getPlanName(), o.getAmount(),
                    o.getPaidAmount(), o.getRefundAmount(), o.getStatus(), AppOrderService.statusText(o, null),
                    o.getPayChannel(), appName, o.getCreatedAt(), o.getPaidAt());
        }).toList();
    }

    private Map<Long, String> appNames() {
        return appMapper.selectList(null).stream()
                .collect(Collectors.toMap(MiniApp::getId, MiniApp::getName, (a, b) -> a, HashMap::new));
    }
}
