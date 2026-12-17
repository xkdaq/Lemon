package com.lemon.biz.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.biz.ai.entity.AiAnalysis;
import com.lemon.biz.ai.mapper.AiAnalysisMapper;
import com.lemon.biz.ai.mapper.AiCallLogMapper;
import com.lemon.biz.ai.mapper.AiViewMapper;
import com.lemon.biz.content.dto.QuestionReqs.OptionItem;
import com.lemon.biz.content.entity.Chapter;
import com.lemon.biz.content.entity.Question;
import com.lemon.biz.content.entity.QuestionBank;
import com.lemon.biz.content.mapper.ChapterMapper;
import com.lemon.biz.content.mapper.QuestionBankMapper;
import com.lemon.biz.content.mapper.QuestionMapper;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.system.entity.SysAdmin;
import com.lemon.biz.system.mapper.SysAdminMapper;
import com.lemon.common.BizException;
import com.lemon.common.HtmlUtil;
import com.lemon.common.JsonUtil;
import com.lemon.common.PageQuery;
import com.lemon.common.PageResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import tools.jackson.core.type.TypeReference;

/**
 * 管理端：AI 解析内容（查看、修改、重新生成、删除）和统计（查看次数、调用次数、tokens、费用）。
 */
@Service
@RequiredArgsConstructor
public class AiAdminService {

    private static final int STEM_PREVIEW = 80;
    public static final int MAX_CONTENT = 5000;
    private static final TypeReference<List<OptionItem>> OPTIONS_TYPE = new TypeReference<>() {
    };

    private final AiAnalysisMapper mapper;
    private final AiViewMapper viewMapper;
    private final AiCallLogMapper callLogMapper;
    private final QuestionMapper questionMapper;
    private final QuestionBankMapper bankMapper;
    private final ChapterMapper chapterMapper;
    private final SysAdminMapper adminMapper;
    private final SysConfigService config;
    private final AiAnalysisService aiService;

    // ==================== 内容 ====================

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class AiQuery extends PageQuery {
        private Long moduleId;
        private Long bankId;
        /** 题目 ID，或题干 / 解析内容里的文字 */
        private String keyword;
        /** 1 AI 生成 2 管理员修改过 */
        private Integer source;
        /** 1 只看 AI 认为答案存疑的 */
        private Integer doubt;
        /** 排序：updated（最近更新，默认） / views（查看次数） */
        private String sort;
    }

    /** 列表行；stemText 为题干纯文本预览，questionExists=false 表示题目已删除 */
    public record AiRow(Long id, Long questionId, Integer questionType, String stemText, boolean questionExists,
                        Long bankId, String bankName, String chapterName, String content, String model,
                        Integer source, Integer doubt, String editedBy, Integer viewCount,
                        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
                        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime updatedAt) {
    }

    /** 编辑用：题目原文 + AI 解析 */
    public record AiDetail(Long id, Long questionId, Integer questionType, String stem, List<OptionItem> options,
                           String answer, String analysis, String bankName, String chapterName,
                           String content, String model, Integer source, Integer doubt, String editedBy, Integer viewCount,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime updatedAt) {
    }

    public PageResult<AiRow> page(AiQuery q) {
        LambdaQueryWrapper<AiAnalysis> w = Wrappers.<AiAnalysis>lambdaQuery()
                .eq(q.getBankId() != null, AiAnalysis::getBankId, q.getBankId())
                .eq(q.getSource() != null, AiAnalysis::getSource, q.getSource())
                .eq(Integer.valueOf(1).equals(q.getDoubt()), AiAnalysis::getDoubt, 1)
                .apply(q.getModuleId() != null && q.getBankId() == null,
                        "bank_id IN (SELECT id FROM question_bank WHERE module_id = {0})", q.getModuleId());
        if (StringUtils.hasText(q.getKeyword())) {
            String kw = q.getKeyword().trim();
            if (kw.matches("\\d{1,18}")) {
                w.eq(AiAnalysis::getQuestionId, Long.parseLong(kw));
            } else {
                w.and(x -> x.like(AiAnalysis::getContent, kw).or()
                        .apply("question_id IN (SELECT id FROM question WHERE stem LIKE CONCAT('%', {0}, '%'))", kw));
            }
        }
        if ("views".equals(q.getSort())) {
            w.orderByDesc(AiAnalysis::getViewCount);
        } else {
            w.orderByDesc(AiAnalysis::getUpdatedAt);
        }
        w.orderByDesc(AiAnalysis::getId);
        var page = mapper.selectPage(q.toPage(), w);
        List<AiAnalysis> rows = page.getRecords();
        Map<Long, Question> questions = byId(rows, AiAnalysis::getQuestionId, questionMapper::selectByIds, Question::getId);
        Map<Long, QuestionBank> banks = byId(rows, AiAnalysis::getBankId, bankMapper::selectByIds, QuestionBank::getId);
        Set<Long> chapterIds = questions.values().stream().map(Question::getChapterId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> chapters = chapterIds.isEmpty() ? Collections.emptyMap() : chapterMapper.selectByIds(chapterIds).stream()
                .collect(Collectors.toMap(Chapter::getId, Chapter::getName, (a, b) -> a));
        Map<Long, String> admins = adminNames(rows.stream().map(AiAnalysis::getEditedBy).toList());
        return PageResult.of(page, a -> {
            Question qu = questions.get(a.getQuestionId());
            QuestionBank b = banks.get(a.getBankId());
            return new AiRow(a.getId(), a.getQuestionId(), qu == null ? null : qu.getType(),
                    qu == null ? null : preview(qu.getStem()), qu != null, a.getBankId(), b == null ? null : b.getName(),
                    qu == null ? null : chapters.get(qu.getChapterId()), a.getContent(), a.getModel(), a.getSource(),
                    a.getDoubt(), admins.get(a.getEditedBy()), a.getViewCount(), a.getCreatedAt(), a.getUpdatedAt());
        });
    }

    /** 按题目查（还没生成过时 id / content 为空，可以直接生成） */
    public AiDetail detail(Long questionId) {
        Question q = BizException.notNull(questionMapper.selectById(questionId), "题目不存在或已删除");
        return toDetail(q, aiService.findByQuestion(questionId));
    }

    public AiDetail update(Long questionId, String content, Integer doubt, Long adminId) {
        AiAnalysis a = BizException.notNull(aiService.findByQuestion(questionId), "这道题还没有 AI 解析");
        String text = content == null ? "" : content.replace("\r\n", "\n").strip();
        BizException.throwIf(text.isEmpty(), "解析内容不能为空");
        BizException.throwIf(text.length() > MAX_CONTENT, "解析内容最多 " + MAX_CONTENT + " 字");
        a.setContent(text);
        a.setSource(AiAnalysis.SOURCE_EDITED);
        a.setEditedBy(adminId);
        if (doubt != null) {
            a.setDoubt(doubt);
        }
        mapper.updateById(a);
        return detail(questionId);
    }

    public AiDetail regenerate(Long questionId, Long adminId) {
        Question q = BizException.notNull(questionMapper.selectById(questionId), "题目不存在或已删除");
        return toDetail(q, aiService.regenerate(q, adminId));
    }

    /** 删除后，下次有用户点「AI解析」会重新生成 */
    public void delete(Collection<Long> questionIds) {
        if (questionIds != null && !questionIds.isEmpty()) {
            mapper.delete(Wrappers.<AiAnalysis>lambdaQuery().in(AiAnalysis::getQuestionId, questionIds));
        }
    }

    private AiDetail toDetail(Question q, AiAnalysis a) {
        QuestionBank b = q.getBankId() == null ? null : bankMapper.selectById(q.getBankId());
        Chapter c = q.getChapterId() == null ? null : chapterMapper.selectById(q.getChapterId());
        List<OptionItem> options = JsonUtil.parse(q.getOptions(), OPTIONS_TYPE);
        String editedBy = a == null ? null : adminNames(Collections.singletonList(a.getEditedBy())).get(a.getEditedBy());
        return new AiDetail(a == null ? null : a.getId(), q.getId(), q.getType(), q.getStem(),
                options == null ? List.of() : options, q.getAnswer(), q.getAnalysis(),
                b == null ? null : b.getName(), c == null ? null : c.getName(),
                a == null ? null : a.getContent(), a == null ? null : a.getModel(), a == null ? null : a.getSource(),
                a == null ? null : a.getDoubt(), editedBy, a == null ? null : a.getViewCount(),
                a == null ? null : a.getUpdatedAt());
    }

    // ==================== 统计 ====================

    /**
     * 一天的数据
     *
     * @param views       打开 AI 解析的次数
     * @param viewUsers   打开的人数
     * @param cachedViews 其中直接用缓存的次数（没调 DeepSeek）
     * @param calls       调用 DeepSeek 的次数（含失败、含管理员重新生成）
     */
    public record AiDay(@JsonFormat(pattern = "yyyy-MM-dd") LocalDate date, long views, long viewUsers, long cachedViews,
                        long calls, long failed, long adminCalls, long inputTokens, long cachedInputTokens,
                        long outputTokens, BigDecimal cost) {
    }

    /**
     * @param enabled       填了 API Key
     * @param analysisCount 已生成（缓存）的题数
     * @param bankCount     开了 AI 解析的题库数
     */
    public record AiStats(boolean enabled, String model, long analysisCount, long editedCount, long doubtCount,
                          long bankCount, BigDecimal todayCost, BigDecimal monthCost, BigDecimal totalCost,
                          long periodUsers, List<AiDay> days) {
    }

    public AiStats stats(int days) {
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(days - 1L);
        LocalDateTime fromTime = from.atStartOfDay();
        LocalDateTime toTime = today.plusDays(1).atStartOfDay();
        Map<LocalDate, AiViewMapper.DayRow> views = viewMapper.byDay(fromTime, toTime).stream()
                .collect(Collectors.toMap(AiViewMapper.DayRow::getD, Function.identity()));
        Map<LocalDate, AiCallLogMapper.DayRow> calls = callLogMapper.byDay(fromTime, toTime).stream()
                .collect(Collectors.toMap(AiCallLogMapper.DayRow::getD, Function.identity()));
        List<AiDay> list = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            AiViewMapper.DayRow v = views.get(d);
            AiCallLogMapper.DayRow c = calls.get(d);
            list.add(new AiDay(d, v == null ? 0 : v.getViews(), v == null ? 0 : v.getUsers(), v == null ? 0 : v.getCached(),
                    c == null ? 0 : c.getCalls(), c == null ? 0 : c.getFailed(), c == null ? 0 : c.getAdminCalls(),
                    c == null ? 0 : c.getHitTokens() + c.getMissTokens(), c == null ? 0 : c.getHitTokens(),
                    c == null ? 0 : c.getOutputTokens(), c == null || c.getCost() == null ? BigDecimal.ZERO : c.getCost()));
        }
        long analysisCount = mapper.selectCount(null);
        long edited = mapper.selectCount(Wrappers.<AiAnalysis>lambdaQuery().eq(AiAnalysis::getSource, AiAnalysis.SOURCE_EDITED));
        long doubt = mapper.selectCount(Wrappers.<AiAnalysis>lambdaQuery().eq(AiAnalysis::getDoubt, 1));
        long bankCount = bankMapper.selectCount(Wrappers.<QuestionBank>lambdaQuery().eq(QuestionBank::getAiAnalysis, 1));
        return new AiStats(aiService.enabled(), config.getString(SysConfigService.AI_MODEL, "deepseek-flash"),
                analysisCount, edited, doubt, bankCount,
                callLogMapper.cost(today.atStartOfDay(), null),
                callLogMapper.cost(today.withDayOfMonth(1).atStartOfDay(), null),
                callLogMapper.cost(null, null),
                viewMapper.users(fromTime, toTime), list);
    }

    // ==================== 工具 ====================

    private Map<Long, String> adminNames(Collection<Long> ids) {
        Set<Long> set = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        return set.isEmpty() ? Collections.emptyMap() : adminMapper.selectByIds(set).stream()
                .collect(Collectors.toMap(SysAdmin::getId,
                        a -> StringUtils.hasText(a.getNickname()) ? a.getNickname() : a.getUsername(), (x, y) -> x));
    }

    private static <T> Map<Long, T> byId(List<AiAnalysis> rows, Function<AiAnalysis, Long> key,
                                         Function<Collection<Long>, List<T>> loader, Function<T, Long> id) {
        Set<Long> ids = rows.stream().map(key).filter(Objects::nonNull).collect(Collectors.toSet());
        return ids.isEmpty() ? Collections.emptyMap() : loader.apply(ids).stream()
                .collect(Collectors.toMap(id, Function.identity(), (a, b) -> a));
    }

    private static String preview(String html) {
        String text = HtmlUtil.htmlToText(html).replaceAll("\\s+", " ").strip();
        return text.length() > STEM_PREVIEW ? text.substring(0, STEM_PREVIEW) + "…" : text;
    }
}
