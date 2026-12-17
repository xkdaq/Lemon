package com.lemon.biz.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.ai.entity.AiAnalysis;
import com.lemon.biz.ai.entity.AiCallLog;
import com.lemon.biz.ai.entity.AiView;
import com.lemon.biz.ai.mapper.AiAnalysisMapper;
import com.lemon.biz.ai.mapper.AiCallLogMapper;
import com.lemon.biz.ai.mapper.AiViewMapper;
import com.lemon.biz.ai.service.DeepSeekClient.AiException;
import com.lemon.biz.ai.service.DeepSeekClient.Usage;
import com.lemon.biz.content.entity.Question;
import com.lemon.biz.content.entity.QuestionBank;
import com.lemon.biz.content.enums.QuestionType;
import com.lemon.biz.content.mapper.QuestionBankMapper;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.common.BizException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * AI 解析（用户端）：做完选择题点「AI解析」，调用 DeepSeek 生成本题解析。
 * <ul>
 *   <li>按题缓存：同一道题只生成一次（ai_analysis），之后所有用户直接看缓存；管理员可修改、重新生成</li>
 *   <li>开关：系统参数里没填 API Key 时整体关闭；题库上的 ai_analysis 控制哪些题库显示；只支持单选 / 多选 / 判断</li>
 *   <li>边生成边显示：后台线程流式调用 DeepSeek，已生成的文字写进 Redis，用户端每秒轮询一次取最新内容。
 *       同一道题同时只生成一次（Redis 锁），多人同时点也只调一次</li>
 *   <li>限额：每人每天最多看 N 道题（系统参数 ai.daily_limit，重复看同一题不算）</li>
 * </ul>
 * 权限（这道题的答案是否已公布）由调用方先用 PracticeService.revealedQuestion 校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAnalysisService {

    public static final String DONE = "done";
    public static final String GENERATING = "generating";
    public static final String FAILED = "failed";

    private static final String LOCK = "ai:gen:";
    private static final String BUF = "ai:buf:";
    private static final String ERR = "ai:err:";
    /** 一次生成的最长时间（锁和缓冲的过期时间要比 DeepSeekClient 的总超时长） */
    private static final Duration GEN_TTL = Duration.ofSeconds(150);
    /** 生成中的文字多久写一次 Redis */
    private static final long FLUSH_MS = 300;
    private static final int MAX_TOKENS = 1500;
    private static final String DEFAULT_MODEL = "deepseek-flash";
    private static final ZoneId CN = ZoneId.of("Asia/Shanghai");

    private static final AtomicInteger THREADS = new AtomicInteger();
    /** 生成线程池：DeepSeek 一次要 10~30 秒，最多同时 6 个，排队 30 个，再多就提示稍后再试 */
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(2, 6, 60, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(30), r -> {
                Thread t = new Thread(r, "ai-analysis-" + THREADS.incrementAndGet());
                t.setDaemon(true);
                return t;
            });

    private final AiAnalysisMapper analysisMapper;
    private final AiViewMapper viewMapper;
    private final AiCallLogMapper callLogMapper;
    private final QuestionBankMapper bankMapper;
    private final SysConfigService config;
    private final StringRedisTemplate redis;
    private final DeepSeekClient client;
    private final AiPrompt prompt;
    private final MiniAppService miniApps;

    /**
     * 打开 / 轮询的结果
     *
     * @param status  done 已生成 / generating 生成中（content 是已生成的部分）/ failed 失败（error 是原因）
     * @param content 解析内容（纯文本）
     */
    public record AiResult(String status, String content, String error) {
    }

    // ==================== 开关 ====================

    /** 总开关：填了 DeepSeek API Key */
    public boolean enabled() {
        return !config.getString(SysConfigService.AI_API_KEY, "").isBlank();
    }

    /** 只支持选择题（单选 / 多选 / 判断） */
    public static boolean supports(Question q) {
        Integer t = q.getType();
        return t != null && (t == QuestionType.SINGLE.getCode() || t == QuestionType.MULTIPLE.getCode()
                || t == QuestionType.JUDGE.getCode());
    }

    /**
     * 当前端能不能用 AI 解析：小程序要在「小程序管理」里打开（提审可能要额外资质，默认关）；
     * 网页端、管理端（{@link MiniAppService#current()} 为 null）不限
     */
    public boolean endAllows() {
        MiniApp app = miniApps.current();
        return app == null || !app.isMini() || Integer.valueOf(1).equals(app.getMpAi());
    }

    /** 这些题库里开了 AI 解析的；总开关关着、当前小程序没打开返回空 */
    public Set<Long> enabledBanks(Collection<Long> bankIds) {
        Set<Long> ids = bankIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty() || !enabled() || !endAllows()) {
            return Collections.emptySet();
        }
        return bankMapper.selectList(Wrappers.<QuestionBank>lambdaQuery()
                        .select(QuestionBank::getId).in(QuestionBank::getId, ids).eq(QuestionBank::getAiAnalysis, 1))
                .stream().map(QuestionBank::getId).collect(Collectors.toSet());
    }

    private void checkAvailable(Question q) {
        BizException.throwIf(!supports(q), "只有选择题可以看 AI 解析");
        BizException.throwIf(!endAllows(), "小程序暂未开放 AI 解析");
        BizException.throwIf(enabledBanks(Set.of(q.getBankId())).isEmpty(), "这个题库没有开通 AI 解析");
    }

    // ==================== 用户端 ====================

    /** 用户点「AI解析」：有缓存直接返回；没有就开始生成（已经有人在生成就等着） */
    public AiResult open(Long userId, Question q) {
        checkAvailable(q);
        checkDailyLimit(userId, q.getId());
        AiAnalysis cached = findByQuestion(q.getId());
        AiView view = new AiView();
        view.setUserId(userId);
        view.setQuestionId(q.getId());
        view.setCached(cached != null ? 1 : 0);
        viewMapper.insert(view);
        if (cached != null) {
            analysisMapper.incrementView(q.getId());
            return new AiResult(DONE, cached.getContent(), null);
        }
        startGeneration(q, userId);
        return poll(q);
    }

    /** 轮询生成进度 */
    public AiResult poll(Question q) {
        Long id = q.getId();
        // 先看锁再看缓存：生成线程是先写缓存再删锁，这样不会在两步之间误判为失败
        if (Boolean.TRUE.equals(redis.hasKey(LOCK + id))) {
            String partial = redis.opsForValue().get(BUF + id);
            return new AiResult(GENERATING, partial == null ? "" : AiPrompt.cleanPartial(partial), null);
        }
        AiAnalysis cached = findByQuestion(id);
        if (cached != null) {
            return new AiResult(DONE, cached.getContent(), null);
        }
        String err = redis.opsForValue().get(ERR + id);
        return new AiResult(FAILED, null, err != null ? "AI 解析生成失败，请稍后重试" : "AI 解析还没有生成，请重新打开");
    }

    private void checkDailyLimit(Long userId, Long questionId) {
        int limit = config.getInt(SysConfigService.AI_DAILY_LIMIT, 50);
        if (limit <= 0) {
            return;
        }
        LocalDateTime today = LocalDate.now().atStartOfDay();
        long used = viewMapper.countQuestions(userId, today, today.plusDays(1), questionId);
        BizException.throwIf(used >= limit, "今天的 AI 解析次数已经用完了（每天 " + limit + " 道题），明天再来吧");
    }

    /** 开始后台生成；已经在生成就什么也不做 */
    private void startGeneration(Question q, Long userId) {
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(LOCK + q.getId(), "1", GEN_TTL))) {
            return;
        }
        redis.delete(ERR + q.getId());
        try {
            POOL.execute(() -> {
                try {
                    generate(q, userId, null);
                } catch (Exception e) {
                    // generate 里已经记录了失败
                    log.debug("AI 解析生成失败 question={}: {}", q.getId(), e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            redis.delete(LOCK + q.getId());
            throw new BizException("现在看 AI 解析的人太多了，请稍后再试");
        }
    }

    // ==================== 管理端 ====================

    /** 管理员重新生成（或给还没生成过的题生成）：同步调用，返回新内容 */
    public AiAnalysis regenerate(Question q, Long adminId) {
        BizException.throwIf(!enabled(), "还没有配置 DeepSeek API Key（系统参数 ai.deepseek_api_key）");
        BizException.throwIf(!supports(q), "只有选择题可以生成 AI 解析");
        BizException.throwIf(!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(LOCK + q.getId(), "1", GEN_TTL)),
                "这道题正在生成中，请稍后刷新");
        redis.delete(ERR + q.getId());
        try {
            return generate(q, null, adminId);
        } catch (AiException e) {
            throw new BizException("生成失败：" + e.getMessage());
        }
    }

    /** 后台「测试 DeepSeek 连接」：用当前的 API Key 和模型发一句话，返回结果说明 */
    public String test() {
        BizException.throwIf(!enabled(), "还没有填写 DeepSeek API Key（ai.deepseek_api_key）");
        String model = config.getString(SysConfigService.AI_MODEL, DEFAULT_MODEL);
        long start = System.currentTimeMillis();
        try {
            DeepSeekClient.Result r = client.chat(config.getString(SysConfigService.AI_API_KEY, ""), model,
                    "你是一个接口连通性测试助手。", "请只回复：连接正常", 20, t -> {
                    });
            return "连接成功：模型 " + model + " 回复「" + r.content().strip() + "」，用时 "
                    + String.format("%.1f", (System.currentTimeMillis() - start) / 1000.0) + " 秒";
        } catch (AiException e) {
            throw new BizException("连接失败：" + e.getMessage());
        }
    }

    public AiAnalysis findByQuestion(Long questionId) {
        return analysisMapper.selectOne(Wrappers.<AiAnalysis>lambdaQuery().eq(AiAnalysis::getQuestionId, questionId));
    }

    // ==================== 生成 ====================

    /** 调 DeepSeek 生成并保存；调用前必须已拿到锁，结束后释放 */
    private AiAnalysis generate(Question q, Long userId, Long adminId) {
        long start = System.currentTimeMillis();
        String model = config.getString(SysConfigService.AI_MODEL, DEFAULT_MODEL);
        boolean peak = isPeak(ZonedDateTime.now(CN));
        String bufKey = BUF + q.getId();
        long[] lastFlush = {0};
        try {
            AiPrompt.Built p = prompt.build(q);
            DeepSeekClient.Result r = client.chat(config.getString(SysConfigService.AI_API_KEY, ""), model,
                    AiPrompt.SYSTEM, p.user(), MAX_TOKENS, text -> {
                        long now = System.currentTimeMillis();
                        if (now - lastFlush[0] >= FLUSH_MS) {
                            lastFlush[0] = now;
                            redis.opsForValue().set(bufKey, text, GEN_TTL);
                        }
                    });
            boolean doubt = AiPrompt.hasDoubt(r.content());
            String content = AiPrompt.clean(r.content());
            if (content.length() < 10) {
                throw new AiException("返回内容为空", r.usage());
            }
            AiAnalysis saved = save(q, content, model, doubt, adminId);
            logCall(q.getId(), userId, adminId, model, null, r.usage(), peak, start);
            return saved;
        } catch (AiException e) {
            logCall(q.getId(), userId, adminId, model, e.getMessage(), e.usage(), peak, start);
            redis.opsForValue().set(ERR + q.getId(), e.getMessage(), Duration.ofSeconds(30));
            throw e;
        } catch (RuntimeException e) {
            log.warn("AI 解析生成出错 question={}", q.getId(), e);
            logCall(q.getId(), userId, adminId, model, "系统错误：" + e.getMessage(), Usage.NONE, peak, start);
            redis.opsForValue().set(ERR + q.getId(), "系统错误", Duration.ofSeconds(30));
            throw new AiException("系统错误：" + e.getMessage(), null);
        } finally {
            // 先删缓冲再删锁：poll 看到锁没了时，结果一定已经落库（或已记下失败）
            redis.delete(bufKey);
            redis.delete(LOCK + q.getId());
        }
    }

    private AiAnalysis save(Question q, String content, String model, boolean doubt, Long adminId) {
        AiAnalysis a = findByQuestion(q.getId());
        boolean create = a == null;
        if (create) {
            a = new AiAnalysis();
            a.setQuestionId(q.getId());
            a.setViewCount(0);
        }
        a.setBankId(q.getBankId());
        a.setContent(content);
        a.setModel(model);
        a.setSource(AiAnalysis.SOURCE_AI);
        a.setDoubt(doubt ? 1 : 0);
        a.setEditedBy(adminId);
        if (create) {
            analysisMapper.insert(a);
            if (adminId == null) {
                // 触发生成的这次查看也算一次
                analysisMapper.incrementView(q.getId());
                a.setViewCount(1);
            }
        } else {
            analysisMapper.updateById(a);
        }
        return a;
    }

    private void logCall(Long questionId, Long userId, Long adminId, String model, String error, Usage usage,
                         boolean peak, long start) {
        try {
            AiCallLog l = new AiCallLog();
            l.setQuestionId(questionId);
            l.setUserId(userId);
            l.setAdminId(adminId);
            l.setModel(model);
            l.setSuccess(error == null ? 1 : 0);
            l.setError(error == null ? null : error.length() > 250 ? error.substring(0, 250) : error);
            l.setPromptHitTokens(usage.hit());
            l.setPromptMissTokens(usage.miss());
            l.setCompletionTokens(usage.output());
            l.setCost(cost(usage, peak));
            l.setPeak(peak ? 1 : 0);
            l.setDurationMs((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start));
            callLogMapper.insert(l);
        } catch (Exception e) {
            log.warn("AI 调用记录保存失败: {}", e.getMessage());
        }
    }

    // ==================== 费用 ====================

    /**
     * DeepSeek 高峰时段：北京时间周一至周五 9:00–12:00、14:00–18:00（法定节假日全天是空闲时段，这里不区分，按高峰估算）。
     */
    static boolean isPeak(ZonedDateTime t) {
        DayOfWeek d = t.getDayOfWeek();
        if (d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY) {
            return false;
        }
        LocalTime time = t.toLocalTime();
        return (!time.isBefore(LocalTime.of(9, 0)) && time.isBefore(LocalTime.of(12, 0)))
                || (!time.isBefore(LocalTime.of(14, 0)) && time.isBefore(LocalTime.of(18, 0)));
    }

    /** 按系统参数里的单价（元 / 百万 tokens，高峰价）估算费用；空闲时段半价 */
    BigDecimal cost(Usage u, boolean peak) {
        BigDecimal total = price(SysConfigService.AI_PRICE_INPUT_HIT, "0.04").multiply(BigDecimal.valueOf(u.hit()))
                .add(price(SysConfigService.AI_PRICE_INPUT_MISS, "2").multiply(BigDecimal.valueOf(u.miss())))
                .add(price(SysConfigService.AI_PRICE_OUTPUT, "8").multiply(BigDecimal.valueOf(u.output())));
        total = total.divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.HALF_UP);
        return peak ? total : total.divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal price(String key, String def) {
        try {
            return new BigDecimal(config.getString(key, def));
        } catch (NumberFormatException e) {
            return new BigDecimal(def);
        }
    }
}
