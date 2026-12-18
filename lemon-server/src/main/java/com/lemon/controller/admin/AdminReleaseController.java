package com.lemon.controller.admin;

import com.lemon.biz.release.service.ReleaseAdminService;
import com.lemon.biz.release.service.ReleaseAdminService.Query;
import com.lemon.biz.release.service.ReleaseAdminService.ReleaseSave;
import com.lemon.biz.release.service.ReleaseAdminService.ReleaseVO;
import com.lemon.biz.release.service.ReleaseAdminService.StatusChange;
import com.lemon.biz.release.service.ReleaseAdminService.TargetSummary;
import com.lemon.common.PageResult;
import com.lemon.common.R;
import com.lemon.security.StpAdminUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 发布记录：各端（小程序 / 网页端 / 管理后台 / 后端）每次提审、发布的登记，以及各端当前线上版本。仅超级管理员（WebConfig 路由鉴权）。
 */
@Tag(name = "管理端-发布记录")
@RestController
@RequestMapping("/api/admin/releases")
@RequiredArgsConstructor
public class AdminReleaseController {

    private final ReleaseAdminService service;

    @Operation(summary = "各端当前线上版本和进行中的提审")
    @GetMapping("/summary")
    public R<List<TargetSummary>> summary() {
        return R.ok(service.summary());
    }

    @Operation(summary = "发布记录分页（key：app:{小程序 id} / admin / server）")
    @GetMapping
    public R<PageResult<ReleaseVO>> page(@Valid Query query) {
        return R.ok(service.page(query));
    }

    @Operation(summary = "登记一次提审或发布")
    @PostMapping
    public R<Long> create(@Valid @RequestBody ReleaseSave req) {
        return R.ok(service.create(StpAdminUtil.adminId(), req));
    }

    @Operation(summary = "修改")
    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody ReleaseSave req) {
        service.update(id, req);
        return R.ok();
    }

    @Operation(summary = "快捷改状态：通过 / 未通过 / 撤回 / 发布 / 回退")
    @PutMapping("/{id}/status")
    public R<Void> changeStatus(@PathVariable Long id, @Valid @RequestBody StatusChange req) {
        service.changeStatus(id, req);
        return R.ok();
    }

    @Operation(summary = "删除")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return R.ok();
    }
}
