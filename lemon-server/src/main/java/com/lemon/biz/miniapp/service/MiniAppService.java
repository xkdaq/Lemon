package com.lemon.biz.miniapp.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.lemon.biz.access.entity.UserModuleAccess;
import com.lemon.biz.access.mapper.UserModuleAccessMapper;
import com.lemon.biz.content.entity.ExamModule;
import com.lemon.biz.content.mapper.ExamModuleMapper;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.entity.MiniAppModule;
import com.lemon.biz.miniapp.mapper.MiniAppMapper;
import com.lemon.biz.miniapp.mapper.MiniAppModuleMapper;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.common.Status;
import com.lemon.config.BrandProperties;
import com.lemon.security.StpAppUtil;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Arrays;
import java.util.Collection;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 「端」：用户端请求来自哪个小程序（或网页端），以及这个端显示哪些模块。
 * <p>
 * 识别：小程序请求带 X-App-Id 请求头（前端读 getAccountInfoSync 得到）；老版本小程序没带这个头，
 * 用微信自动带的 Referer（https://servicewechat.com/{appid}/{version}/page-frame.html）识别；都没有就是网页端。
 * 只对 /api/app/ 下的请求生效；管理端接口、定时任务不按端过滤（{@link #current()} 返回 null）。
 * <p>
 * 后台没添加过的 AppID 当成「未配置的小程序」：显示全部模块，微信接口在生产环境不可用（开发环境走 mock）。
 * <p>
 * 设了「仅开通的用户可见」的模块（module.grant_only），在用户端只对开通了且没到期的用户显示，
 * 和「端没勾选」一样处理（列表不出现、题库打不开），所以统一放在 {@link #moduleFilter()} 里。
 */
@Service
@RequiredArgsConstructor
public class MiniAppService {

    public static final String HEADER = "X-App-Id";
    public static final Pattern APPID = Pattern.compile("^wx[0-9a-z]{16}$");
    private static final Pattern REFERER = Pattern.compile("^https://servicewechat\\.com/(wx[0-9a-z]{16})/");
    private static final String ATTR_APP = MiniAppService.class.getName() + ".app";
    private static final String ATTR_FILTER = MiniAppService.class.getName() + ".filter";

    private final MiniAppMapper appMapper;
    private final MiniAppModuleMapper appModuleMapper;
    private final ExamModuleMapper moduleMapper;
    private final UserModuleAccessMapper accessMapper;
    private final BrandProperties brand;

    // ==================== 识别 ====================

    /** 请求里的小程序 AppID：先看 X-App-Id，再看 Referer；网页端返回 null */
    public static String requestAppid(HttpServletRequest req) {
        String header = req.getHeader(HEADER);
        if (header != null && APPID.matcher(header.trim()).matches()) {
            return header.trim();
        }
        String referer = req.getHeader("Referer");
        if (referer != null) {
            Matcher m = REFERER.matcher(referer);
            if (m.find()) {
                return m.group(1);
            }
        }
        return null;
    }

    /** 当前用户端请求来自哪个端；不是用户端请求时返回 null（不按端过滤） */
    public MiniApp current() {
        HttpServletRequest req = request();
        if (req == null || !req.getRequestURI().startsWith("/api/app/")) {
            return null;
        }
        if (req.getAttribute(ATTR_APP) instanceof MiniApp cached) {
            return cached;
        }
        String appid = requestAppid(req);
        MiniApp app = appid == null ? web() : byAppid(appid);
        req.setAttribute(ATTR_APP, app);
        return app;
    }

    /**
     * 微信相关操作（登录、下单、生成小程序码）用哪个小程序：请求来自小程序就是它；
     * 否则（接口测试、本地联调直接调接口）用默认小程序。
     */
    public MiniApp wxApp() {
        MiniApp app = current();
        return app != null && app.isMini() ? app : defaultMini();
    }

    /** 默认小程序：最早添加的那个（老的消息推送地址、没记 AppID 的老订单都按它处理）；一个都没有时是未配置的空壳 */
    public MiniApp defaultMini() {
        MiniApp m = appMapper.selectOne(Wrappers.<MiniApp>lambdaQuery().eq(MiniApp::getType, MiniApp.TYPE_MINI)
                .orderByAsc(MiniApp::getId).last("LIMIT 1"));
        return m != null ? m : unconfigured("");
    }

    /** 按 AppID 找小程序；为空时是默认小程序，后台没添加过的是未配置的空壳 */
    public MiniApp byAppid(String appid) {
        if (appid == null || appid.isBlank()) {
            return defaultMini();
        }
        MiniApp m = appMapper.selectOne(Wrappers.<MiniApp>lambdaQuery().eq(MiniApp::getAppid, appid.trim()));
        return m != null ? m : unconfigured(appid.trim());
    }

    /** 订单是在哪个小程序下的（查单、退款用它的配置） */
    public MiniApp forOrder(PayOrder o) {
        return byAppid(o.getAppid());
    }

    /** 所有小程序（不含网页端），按添加顺序 */
    public List<MiniApp> minis() {
        return appMapper.selectList(Wrappers.<MiniApp>lambdaQuery().eq(MiniApp::getType, MiniApp.TYPE_MINI)
                .orderByAsc(MiniApp::getId));
    }

    private MiniApp web() {
        MiniApp m = appMapper.selectOne(Wrappers.<MiniApp>lambdaQuery().eq(MiniApp::getType, MiniApp.TYPE_WEB)
                .orderByAsc(MiniApp::getId).last("LIMIT 1"));
        if (m == null) {
            m = new MiniApp();
            m.setType(MiniApp.TYPE_WEB);
            m.setName("网页端");
            m.setAllModules(1);
        }
        return m;
    }

    private static MiniApp unconfigured(String appid) {
        MiniApp m = new MiniApp();
        m.setType(MiniApp.TYPE_MINI);
        m.setName("未配置的小程序");
        m.setAppid(appid);
        m.setAllModules(1);
        m.setXpayEnv(0);
        return m;
    }

    private static HttpServletRequest request() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    // ==================== 模块 ====================

    /**
     * 当前端只显示哪些模块：null = 不限制（显示全部，或不是用户端请求）；否则是能看到的模块 id，
     * 一个都没有时是 {0}（没有 id 为 0 的模块），可以直接用在 SQL 的 IN 里。只看勾选和「仅开通的用户可见」，不看模块上下架。
     */
    public Set<Long> moduleFilter() {
        MiniApp app = current();
        if (app == null) {
            return null;
        }
        HttpServletRequest req = request();
        if (req != null && req.getAttribute(ATTR_FILTER) instanceof Filter cached) {
            return cached.ids();
        }
        Set<Long> ids = computeFilter(app);
        if (req != null) {
            req.setAttribute(ATTR_FILTER, new Filter(ids));
        }
        return ids;
    }

    /** 一次请求里只算一次（结果可能是 null，所以包一层） */
    private record Filter(Set<Long> ids) {
    }

    private Set<Long> computeFilter(MiniApp app) {
        Set<Long> hidden = hiddenGrantOnly();
        Set<Long> ids;
        if (app.showsAllModules()) {
            if (hidden.isEmpty()) {
                return null;
            }
            ids = moduleMapper.selectList(Wrappers.<ExamModule>lambdaQuery().select(ExamModule::getId))
                    .stream().map(ExamModule::getId).collect(Collectors.toCollection(HashSet::new));
        } else {
            ids = new HashSet<>(pickedModuleIds(app));
        }
        ids.removeAll(hidden);
        return ids.isEmpty() ? Set.of(0L) : ids;
    }

    /** 「仅开通的用户可见」的模块里，当前用户没开通（或已到期）的；没登录就是全部这类模块 */
    private Set<Long> hiddenGrantOnly() {
        Set<Long> grantOnly = moduleMapper.selectList(Wrappers.<ExamModule>lambdaQuery().select(ExamModule::getId)
                        .eq(ExamModule::getGrantOnly, 1).eq(ExamModule::getFree, 0))
                .stream().map(ExamModule::getId).collect(Collectors.toCollection(HashSet::new));
        if (grantOnly.isEmpty()) {
            return grantOnly;
        }
        Long userId = StpAppUtil.userIdOrNull();
        if (userId != null) {
            accessMapper.selectList(Wrappers.<UserModuleAccess>lambdaQuery().select(UserModuleAccess::getModuleId)
                            .eq(UserModuleAccess::getUserId, userId)
                            .in(UserModuleAccess::getModuleId, grantOnly)
                            .gt(UserModuleAccess::getExpireAt, LocalDateTime.now()))
                    .forEach(a -> grantOnly.remove(a.getModuleId()));
        }
        return grantOnly;
    }

    /** 当前端能不能看到这个模块（不是用户端请求时总是 true） */
    public boolean visible(Long moduleId) {
        Set<Long> filter = moduleFilter();
        return filter == null || (moduleId != null && filter.contains(moduleId));
    }

    /** 端勾选的模块 id（不管 all_modules） */
    public Set<Long> pickedModuleIds(MiniApp app) {
        if (app.getId() == null) {
            return Set.of();
        }
        return appModuleMapper.selectList(Wrappers.<MiniAppModule>lambdaQuery().eq(MiniAppModule::getAppId, app.getId()))
                .stream().map(MiniAppModule::getModuleId).collect(Collectors.toSet());
    }

    /** 能看到这个模块的其他端，给用户看的叫法（如「柠檬题海」小程序、网页版），当前端看不到时提示用户去哪里用 */
    public List<String> showingElsewhere(Long moduleId) {
        MiniApp cur = current();
        return appMapper.selectList(Wrappers.<MiniApp>lambdaQuery().orderByAsc(MiniApp::getSort).orderByAsc(MiniApp::getId))
                .stream()
                .filter(a -> cur == null || !a.getId().equals(cur.getId()))
                .filter(a -> a.showsAllModules() || pickedModuleIds(a).contains(moduleId))
                .map(a -> a.isMini() ? "「" + displayName(a) + "」小程序" : "网页版").distinct().toList();
    }

    /** 上架的模块里，当前端能看到的（排好序） */
    public List<ExamModule> visibleModules() {
        Set<Long> filter = moduleFilter();
        return moduleMapper.selectList(Wrappers.<ExamModule>lambdaQuery()
                .eq(ExamModule::getStatus, Status.ON)
                .in(filter != null, ExamModule::getId, filter)
                .orderByAsc(ExamModule::getSort).orderByAsc(ExamModule::getId));
    }

    // ==================== 端的设置 ====================

    /** 端在用户端显示的名称：填了「显示名称」用它，否则用品牌名（环境变量 BRAND_NAME） */
    public String displayName(MiniApp app) {
        String n = app == null ? "" : MiniApp.trim(app.getBrandName());
        return n.isEmpty() ? brand.getName() : n;
    }

    /**
     * 公告、轮播图这类「显示在哪些端」的内容，只取当前端能看到的（app_ids 为空 = 所有端）。
     * 不是用户端请求时不过滤。
     */
    public <T> void onlyCurrentApp(LambdaQueryWrapper<T> w, SFunction<T, String> appIds) {
        MiniApp app = current();
        if (app == null) {
            return;
        }
        Long id = app.getId();
        w.and(x -> {
            x.isNull(appIds).or().eq(appIds, "");
            if (id != null) {
                x.or().apply("FIND_IN_SET({0}, app_ids)", id);
            }
        });
    }

    /** 端 id 列表存成逗号分隔；空列表存 null（= 所有端） */
    public static String joinAppIds(Collection<Long> ids) {
        if (ids == null) {
            return null;
        }
        String s = ids.stream().filter(java.util.Objects::nonNull).distinct().sorted()
                .map(String::valueOf).collect(Collectors.joining(","));
        return s.isEmpty() ? null : s;
    }

    public static List<Long> parseAppIds(String s) {
        if (s == null || s.isBlank()) {
            return List.of();
        }
        return Arrays.stream(s.split(",")).map(String::trim).filter(v -> v.matches("\\d+")).map(Long::valueOf).toList();
    }
}
