package com.lemon.controller.admin;

import com.lemon.biz.ai.service.AiAdminService;
import com.lemon.biz.ai.service.AiAdminService.AiDetail;
import com.lemon.biz.ai.service.AiAdminService.AiQuery;
import com.lemon.biz.ai.service.AiAdminService.AiRow;
import com.lemon.common.PageResult;
import com.lemon.common.R;
import com.lemon.security.StpAdminUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** AI 解析内容管理（超级管理员和录题员）；统计和费用在 /api/admin/stats/ai（仅超级管理员） */
@Tag(name = "管理端-AI解析")
@RestController
@RequestMapping("/api/admin/ai-analyses")
@RequiredArgsConstructor
public class AdminAiController {

    private final AiAdminService service;

    @Operation(summary = "AI 解析列表")
    @GetMapping
    public R<PageResult<AiRow>> page(@Valid AiQuery query) {
        return R.ok(service.page(query));
    }

    @Operation(summary = "按题目查看（题目原文 + AI 解析；还没生成过时 content 为空）")
    @GetMapping("/questions/{questionId}")
    public R<AiDetail> detail(@PathVariable Long questionId) {
        return R.ok(service.detail(questionId));
    }

    /** doubt：AI 认为答案存疑的标记，核对后可以去掉（0） */
    public record UpdateReq(@NotBlank @Size(max = AiAdminService.MAX_CONTENT) String content,
                            @Min(0) @Max(1) Integer doubt) {
    }

    @Operation(summary = "修改 AI 解析内容")
    @PutMapping("/questions/{questionId}")
    public R<AiDetail> update(@PathVariable Long questionId, @Valid @RequestBody UpdateReq req) {
        return R.ok(service.update(questionId, req.content(), req.doubt(), StpAdminUtil.adminId()));
    }

    @Operation(summary = "重新生成（覆盖现有内容，包括人工修改过的）；还没生成过的题也可以用它生成")
    @PostMapping("/questions/{questionId}/regenerate")
    public R<AiDetail> regenerate(@PathVariable Long questionId) {
        return R.ok(service.regenerate(questionId, StpAdminUtil.adminId()));
    }

    public record DeleteReq(@NotEmpty @Size(max = 200) List<Long> questionIds) {
    }

    @Operation(summary = "删除（下次有用户打开时重新生成）")
    @PostMapping("/delete")
    public R<Void> delete(@Valid @RequestBody DeleteReq req) {
        service.delete(req.questionIds());
        return R.ok();
    }
}
