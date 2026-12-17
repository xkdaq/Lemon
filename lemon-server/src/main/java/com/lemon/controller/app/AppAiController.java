package com.lemon.controller.app;

import com.lemon.biz.ai.service.AiAnalysisService;
import com.lemon.biz.ai.service.AiAnalysisService.AiResult;
import com.lemon.biz.content.entity.Question;
import com.lemon.biz.practice.service.PracticeService;
import com.lemon.common.R;
import com.lemon.security.StpAppUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 解析：做题页里已经能看答案的选择题才能看（按做题会话校验）。
 * 先 POST 打开（有缓存直接返回，没有就开始生成），生成中每秒 GET 一次取最新内容。
 */
@Tag(name = "用户端-AI解析")
@RestController
@RequestMapping("/api/app/ai-analysis")
@RequiredArgsConstructor
public class AppAiController {

    private final PracticeService practiceService;
    private final AiAnalysisService aiService;

    public record OpenReq(@NotNull Long sessionId, @NotNull Long questionId) {
    }

    @Operation(summary = "打开 AI 解析：status=done 直接给内容；generating 表示生成中（content 是已生成的部分），之后轮询 GET")
    @PostMapping
    public R<AiResult> open(@Valid @RequestBody OpenReq req) {
        Long userId = StpAppUtil.userId();
        Question q = practiceService.revealedQuestion(userId, req.sessionId(), req.questionId());
        return R.ok(aiService.open(userId, q));
    }

    @Operation(summary = "轮询 AI 解析的生成进度")
    @GetMapping
    public R<AiResult> poll(@RequestParam Long sessionId, @RequestParam Long questionId) {
        Question q = practiceService.revealedQuestion(StpAppUtil.userId(), sessionId, questionId);
        return R.ok(aiService.poll(q));
    }
}
