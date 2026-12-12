package com.lemon.controller.admin;

import com.lemon.biz.note.service.NoteAdminService;
import com.lemon.biz.note.service.NoteAdminService.NoteQuery;
import com.lemon.biz.note.service.NoteAdminService.NoteVO;
import com.lemon.common.PageResult;
import com.lemon.common.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 题目笔记（用户的私密笔记）。仅超级管理员（WebConfig 路由鉴权）。
 */
@Tag(name = "管理端-题目笔记")
@RestController
@RequestMapping("/api/admin/notes")
@RequiredArgsConstructor
public class AdminNoteController {

    private final NoteAdminService service;

    public record DeleteReq(@NotEmpty @Size(max = 200) List<Long> ids) {
    }

    @Operation(summary = "笔记列表（可按模块、题库、笔记内容、用户、题目筛选）")
    @GetMapping
    public R<PageResult<NoteVO>> page(@Valid NoteQuery query) {
        return R.ok(service.page(query));
    }

    @Operation(summary = "删除笔记")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        service.delete(List.of(id));
        return R.ok();
    }

    @Operation(summary = "批量删除笔记")
    @PostMapping("/batch-delete")
    public R<Void> batchDelete(@Valid @RequestBody DeleteReq req) {
        service.delete(req.ids());
        return R.ok();
    }
}
