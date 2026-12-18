package com.lemon.biz.release.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.mapper.MiniAppMapper;
import com.lemon.biz.release.entity.AppRelease;
import com.lemon.biz.release.mapper.AppReleaseMapper;
import com.lemon.biz.system.entity.SysAdmin;
import com.lemon.biz.system.mapper.SysAdminMapper;
import com.lemon.common.BizException;
import com.lemon.common.PageQuery;
import com.lemon.common.PageResult;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 管理端「发布记录」：登记每个端（小程序 / 网页端 / 管理后台 / 后端）的每次提审和发布，汇总各端当前线上版本。
 * <p>
 * 端用 key 表示：{@code app:{mini_app.id}}（小程序或网页端）、{@code admin}、{@code server}。
 * 只有微信小程序有审核流程（审核中 → 审核通过 / 未通过 → 已发布）；网页端、后台、后端只有「已发布」「已回退」。
 * 当前线上 = 该端「已发布」里发布时间最新的一条；回退时把它标成「已回退」，上一条已发布的自动变回线上。
 */
@Service
@RequiredArgsConstructor
public class ReleaseAdminService {

    private static final String TIME = "yyyy-MM-dd HH:mm:ss";
    private static final Set<Integer> PENDING = Set.of(AppRelease.REVIEWING, AppRelease.APPROVED);

    private final AppReleaseMapper mapper;
    private final MiniAppMapper appMapper;
    private final SysAdminMapper adminMapper;

    /**
     * 能登记发布的端
     *
     * @param kind        mini 小程序 / web 网页端 / admin 管理后台 / server 后端
     * @param needsReview 有没有审核流程（只有小程序有）
     */
    public record Target(String key, String target, Long appId, String name, String kind, boolean needsReview) {
    }

    /** @param online 是不是这个端当前线上的版本 */
    public record ReleaseVO(Long id, String key, String target, Long appId, String targetName, String version,
                            String commitHash, String content, int status,
                            @JsonFormat(pattern = TIME) LocalDateTime submittedAt,
                            @JsonFormat(pattern = TIME) LocalDateTime reviewedAt,
                            @JsonFormat(pattern = TIME) LocalDateTime releasedAt,
                            String remark, String adminName,
                            @JsonFormat(pattern = TIME) LocalDateTime createdAt, boolean online) {
    }

    /**
     * 一个端的发布概况
     *
     * @param online      当前线上版本，没登记过为 null
     * @param pending     审核中 / 审核通过待发布的（新的在前）
     * @param lastVersion 最近登记的版本号（登记新版本时做参考）
     */
    public record TargetSummary(Target target, ReleaseVO online, List<ReleaseVO> pending, String lastVersion) {
    }

    /** 时间留空时按状态自动补当前时间：审核中补提审时间，审核通过 / 未通过补审核时间，已发布补发布时间 */
    public record ReleaseSave(@NotBlank(message = "请选择端") String target, Long appId,
                              @NotBlank(message = "请填写版本号") @Size(max = 32, message = "版本号最多 32 个字符") String version,
                              @Size(max = 40, message = "提交最多 40 个字符") String commitHash,
                              @Size(max = 1000, message = "更新内容最多 1000 字") String content,
                              @NotNull(message = "请选择状态") Integer status,
                              @JsonFormat(pattern = TIME) LocalDateTime submittedAt,
                              @JsonFormat(pattern = TIME) LocalDateTime reviewedAt,
                              @JsonFormat(pattern = TIME) LocalDateTime releasedAt,
                              @Size(max = 500, message = "备注最多 500 字") String remark) {
    }

    /** 列表上的快捷操作：通过、未通过、撤回、发布、回退；remark 不传表示不改 */
    public record StatusChange(@NotNull(message = "请选择状态") Integer status,
                               @Size(max = 500, message = "备注最多 500 字") String remark) {
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class Query extends PageQuery {
        /** 端：app:{id} / admin / server，空 = 全部 */
        private String key;
        private Integer status;
    }

    // ==================== 查询 ====================

    /** 所有端：小程序和网页端（按「小程序管理」的顺序），再加管理后台、后端 */
    public List<Target> targets() {
        List<Target> list = new ArrayList<>();
        for (MiniApp a : appMapper.selectList(Wrappers.<MiniApp>lambdaQuery()
                .orderByAsc(MiniApp::getSort).orderByAsc(MiniApp::getId))) {
            list.add(appTarget(a));
        }
        list.add(new Target(AppRelease.TARGET_ADMIN, AppRelease.TARGET_ADMIN, null, "管理后台", "admin", false));
        list.add(new Target(AppRelease.TARGET_SERVER, AppRelease.TARGET_SERVER, null, "后端", "server", false));
        return list;
    }

    private static Target appTarget(MiniApp a) {
        return new Target("app:" + a.getId(), AppRelease.TARGET_APP, a.getId(), a.getName(),
                a.isMini() ? "mini" : "web", a.isMini());
    }

    /** 每个端的当前线上版本和进行中的提审 */
    public List<TargetSummary> summary() {
        List<Target> targets = targets();
        Map<String, Target> byKey = byKey(targets);
        List<AppRelease> online = new ArrayList<>();
        List<AppRelease> pending = new ArrayList<>();
        List<String> lastVersions = new ArrayList<>();
        for (Target t : targets) {
            online.add(mapper.selectOne(ofTarget(t).eq(AppRelease::getStatus, AppRelease.RELEASED)
                    .orderByDesc(AppRelease::getReleasedAt).orderByDesc(AppRelease::getId).last("LIMIT 1")));
            AppRelease last = mapper.selectOne(ofTarget(t).orderByDesc(AppRelease::getId).last("LIMIT 1"));
            lastVersions.add(last == null ? null : last.getVersion());
        }
        pending.addAll(mapper.selectList(Wrappers.<AppRelease>lambdaQuery().in(AppRelease::getStatus, PENDING)
                .orderByDesc(AppRelease::getId)));
        Set<Long> onlineIds = online.stream().filter(Objects::nonNull).map(AppRelease::getId).collect(Collectors.toSet());
        List<AppRelease> all = new ArrayList<>(online.stream().filter(Objects::nonNull).toList());
        all.addAll(pending);
        Map<Long, String> admins = adminNames(all);

        List<TargetSummary> result = new ArrayList<>();
        for (int i = 0; i < targets.size(); i++) {
            Target t = targets.get(i);
            AppRelease o = online.get(i);
            List<ReleaseVO> p = pending.stream().filter(r -> key(r).equals(t.key()))
                    .map(r -> toVO(r, byKey, admins, onlineIds)).toList();
            result.add(new TargetSummary(t, o == null ? null : toVO(o, byKey, admins, onlineIds), p, lastVersions.get(i)));
        }
        return result;
    }

    public PageResult<ReleaseVO> page(Query q) {
        LambdaQueryWrapper<AppRelease> w = Wrappers.lambdaQuery();
        if (q.getKey() != null && !q.getKey().isBlank()) {
            Target t = parseKey(q.getKey());
            w.eq(AppRelease::getTarget, t.target()).eq(t.appId() != null, AppRelease::getAppId, t.appId());
        }
        w.eq(q.getStatus() != null, AppRelease::getStatus, q.getStatus());
        // 按事情发生的时间排：补登记的老版本排在它该在的位置，而不是最上面
        w.last("ORDER BY COALESCE(released_at, reviewed_at, submitted_at, created_at) DESC, id DESC");
        var page = mapper.selectPage(q.toPage(), w);
        Map<String, Target> byKey = byKey(targets());
        Map<Long, String> admins = adminNames(page.getRecords());
        Set<Long> onlineIds = onlineIds();
        return PageResult.of(page, r -> toVO(r, byKey, admins, onlineIds));
    }

    /** 各端当前线上那条的 id */
    private Set<Long> onlineIds() {
        return summary().stream().map(TargetSummary::online).filter(Objects::nonNull).map(ReleaseVO::id)
                .collect(Collectors.toSet());
    }

    // ==================== 增删改 ====================

    public Long create(Long adminId, ReleaseSave req) {
        AppRelease r = new AppRelease();
        apply(r, req);
        r.setAdminId(adminId);
        mapper.insert(r);
        return r.getId();
    }

    public void update(Long id, ReleaseSave req) {
        AppRelease r = BizException.notNull(mapper.selectById(id), "发布记录不存在");
        apply(r, req);
        mapper.updateById(r);
    }

    /** 快捷改状态，只允许正常的流转；别的改法用编辑 */
    public void changeStatus(Long id, StatusChange req) {
        AppRelease r = BizException.notNull(mapper.selectById(id), "发布记录不存在");
        int from = r.getStatus();
        int to = req.status();
        boolean ok = switch (to) {
            case AppRelease.APPROVED, AppRelease.REJECTED -> from == AppRelease.REVIEWING;
            case AppRelease.WITHDRAWN -> from == AppRelease.REVIEWING || from == AppRelease.APPROVED;
            // 小程序可以设成审核通过后自动发布，所以审核中也能直接标已发布
            case AppRelease.RELEASED -> from == AppRelease.REVIEWING || from == AppRelease.APPROVED;
            case AppRelease.ROLLED_BACK -> from == AppRelease.RELEASED;
            default -> false;
        };
        BizException.throwIf(!ok, "「" + statusText(from) + "」不能直接改成「" + statusText(to) + "」，请用编辑");
        r.setStatus(to);
        if (req.remark() != null) {
            r.setRemark(blankToNull(req.remark()));
        }
        fillTimes(r, needsReview(r));
        mapper.updateById(r);
    }

    public void delete(Long id) {
        mapper.deleteById(id);
    }

    private void apply(AppRelease r, ReleaseSave req) {
        BizException.throwIf(!AppRelease.TARGETS.contains(req.target()), "请选择端");
        boolean review = false;
        if (AppRelease.TARGET_APP.equals(req.target())) {
            BizException.throwIf(req.appId() == null, "请选择小程序或网页端");
            MiniApp a = BizException.notNull(appMapper.selectById(req.appId()), "小程序不存在");
            review = a.isMini();
            r.setAppId(a.getId());
        } else {
            r.setAppId(null);
        }
        int status = req.status();
        BizException.throwIf(status < AppRelease.REVIEWING || status > AppRelease.ROLLED_BACK, "状态不对");
        BizException.throwIf(!review && status != AppRelease.RELEASED && status != AppRelease.ROLLED_BACK,
                "网页端、管理后台、后端没有审核，状态只能是「已发布」或「已回退」");
        r.setTarget(req.target());
        r.setVersion(req.version().trim());
        r.setCommitHash(blankToNull(req.commitHash()));
        r.setContent(blankToNull(req.content()));
        r.setStatus(status);
        r.setSubmittedAt(review ? req.submittedAt() : null);
        r.setReviewedAt(review ? req.reviewedAt() : null);
        r.setReleasedAt(req.releasedAt());
        r.setRemark(blankToNull(req.remark()));
        fillTimes(r, review);
    }

    /** 按状态补上还空着的时间 */
    private static void fillTimes(AppRelease r, boolean review) {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        int s = r.getStatus();
        if (review && s == AppRelease.REVIEWING && r.getSubmittedAt() == null) {
            r.setSubmittedAt(now);
        }
        if (review && (s == AppRelease.APPROVED || s == AppRelease.REJECTED) && r.getReviewedAt() == null) {
            r.setReviewedAt(now);
        }
        if (s == AppRelease.RELEASED && r.getReleasedAt() == null) {
            r.setReleasedAt(now);
        }
    }

    private boolean needsReview(AppRelease r) {
        if (!AppRelease.TARGET_APP.equals(r.getTarget()) || r.getAppId() == null) {
            return false;
        }
        MiniApp a = appMapper.selectById(r.getAppId());
        return a != null && a.isMini();
    }

    // ==================== 工具 ====================

    private static LambdaQueryWrapper<AppRelease> ofTarget(Target t) {
        return Wrappers.<AppRelease>lambdaQuery().eq(AppRelease::getTarget, t.target())
                .eq(t.appId() != null, AppRelease::getAppId, t.appId());
    }

    private static String key(AppRelease r) {
        return AppRelease.TARGET_APP.equals(r.getTarget()) ? "app:" + r.getAppId() : r.getTarget();
    }

    private static Target parseKey(String key) {
        String k = key.trim();
        if (k.startsWith("app:") && k.substring(4).matches("\\d+")) {
            return new Target(k, AppRelease.TARGET_APP, Long.valueOf(k.substring(4)), "", "", false);
        }
        BizException.throwIf(!AppRelease.TARGET_ADMIN.equals(k) && !AppRelease.TARGET_SERVER.equals(k), "端不对");
        return new Target(k, k, null, "", "", false);
    }

    private static Map<String, Target> byKey(List<Target> targets) {
        return targets.stream().collect(Collectors.toMap(Target::key, t -> t, (a, b) -> a));
    }

    private Map<Long, String> adminNames(List<AppRelease> rows) {
        Set<Long> ids = rows.stream().map(AppRelease::getAdminId).filter(Objects::nonNull).collect(Collectors.toSet());
        return ids.isEmpty() ? Map.of() : adminMapper.selectByIds(ids).stream()
                .collect(Collectors.toMap(SysAdmin::getId, a -> a.getNickname() != null ? a.getNickname() : a.getUsername()));
    }

    private static ReleaseVO toVO(AppRelease r, Map<String, Target> byKey, Map<Long, String> admins, Set<Long> onlineIds) {
        String key = key(r);
        Target t = byKey.get(key);
        String name = t != null ? t.name() : AppRelease.TARGET_APP.equals(r.getTarget()) ? "已删除的小程序" : r.getTarget();
        return new ReleaseVO(r.getId(), key, r.getTarget(), r.getAppId(), name, r.getVersion(), r.getCommitHash(),
                r.getContent(), r.getStatus(), r.getSubmittedAt(), r.getReviewedAt(), r.getReleasedAt(), r.getRemark(),
                r.getAdminId() == null ? null : admins.get(r.getAdminId()), r.getCreatedAt(), onlineIds.contains(r.getId()));
    }

    static String statusText(int s) {
        return switch (s) {
            case AppRelease.REVIEWING -> "审核中";
            case AppRelease.APPROVED -> "审核通过";
            case AppRelease.RELEASED -> "已发布";
            case AppRelease.REJECTED -> "未通过";
            case AppRelease.WITHDRAWN -> "已撤回";
            case AppRelease.ROLLED_BACK -> "已回退";
            default -> "未知";
        };
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
