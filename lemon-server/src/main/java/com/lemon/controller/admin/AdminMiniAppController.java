package com.lemon.controller.admin;

import com.lemon.biz.miniapp.service.MiniAppAdminService;
import com.lemon.biz.miniapp.service.MiniAppAdminService.AppSave;
import com.lemon.biz.miniapp.service.MiniAppAdminService.AppVO;
import com.lemon.common.R;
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
 * 小程序管理：每个小程序的微信配置，以及每个端（小程序 / 网页端）显示哪些模块。仅超级管理员（WebConfig 路由鉴权）。
 */
@Tag(name = "管理端-小程序")
@RestController
@RequestMapping("/api/admin/mini-apps")
@RequiredArgsConstructor
public class AdminMiniAppController {

    private final MiniAppAdminService service;

    @Operation(summary = "小程序和网页端列表（密钥只显示后 4 位）")
    @GetMapping
    public R<List<AppVO>> list() {
        return R.ok(service.list());
    }

    @Operation(summary = "添加小程序")
    @PostMapping
    public R<Long> create(@Valid @RequestBody AppSave req) {
        return R.ok(service.create(req));
    }

    @Operation(summary = "修改（密钥留空表示不改；网页端只改名称、排序和模块）")
    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody AppSave req) {
        service.update(id, req);
        return R.ok();
    }

    @Operation(summary = "删除小程序（有订单的不能删）")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return R.ok();
    }
}
