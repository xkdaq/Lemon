package com.lemon.controller.admin;

import com.lemon.biz.dist.service.DistAdminService;
import com.lemon.biz.dist.service.DistAdminService.DistributorQuery;
import com.lemon.biz.dist.service.DistAdminService.WithdrawalQuery;
import com.lemon.biz.dist.service.DistService;
import com.lemon.common.PageResult;
import com.lemon.common.R;
import com.lemon.security.StpAdminUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分销用户、提现审核。仅超级管理员（WebConfig 路由鉴权）。
 */
@Tag(name = "管理端-分销")
@Validated
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminDistController {

    private final DistAdminService adminService;

    /** ratio：分成比例（%），如 30 或 12.5 */
    public record CreateReq(@NotNull Long userId, @NotNull BigDecimal ratio, @Size(max = 255) String remark) {
    }

    /** status：1 启用 0 停用 */
    public record UpdateReq(BigDecimal ratio, Integer status, @Size(max = 255) String remark) {
    }

    public record PaidReq(@Size(max = 255) String note) {
    }

    public record RejectReq(@Size(max = 255) String reason) {
    }

    @Operation(summary = "分销用户列表（关键字：手机号 / 用户名 / 邀请码），带邀请人数、分成、余额")
    @GetMapping("/distributors")
    public R<PageResult<DistAdminService.DistributorVO>> list(@Valid DistributorQuery query) {
        return R.ok(adminService.page(query));
    }

    @Operation(summary = "分销用户详情")
    @GetMapping("/distributors/{id}")
    public R<DistAdminService.DistributorVO> get(@PathVariable Long id) {
        return R.ok(adminService.get(id));
    }

    @Operation(summary = "设为分销用户（生成邀请码）")
    @PostMapping("/distributors")
    public R<Long> create(@Valid @RequestBody CreateReq req) {
        return R.ok(adminService.create(StpAdminUtil.adminId(), req.userId(), req.ratio(), req.remark()));
    }

    @Operation(summary = "修改比例（只影响以后的订单）/ 启用停用 / 备注")
    @PutMapping("/distributors/{id}")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody UpdateReq req) {
        adminService.update(id, req.ratio(), req.status(), req.remark());
        return R.ok();
    }

    @Operation(summary = "分销用户邀请的用户")
    @GetMapping("/distributors/{id}/invitees")
    public R<PageResult<DistService.InviteeVO>> invitees(@PathVariable Long id,
                                                        @RequestParam(defaultValue = "1") @Min(1) long pageNum,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) long pageSize) {
        return R.ok(adminService.invitees(id, pageNum, pageSize));
    }

    @Operation(summary = "分销用户的分成记录")
    @GetMapping("/distributors/{id}/commissions")
    public R<PageResult<DistService.CommissionVO>> commissions(@PathVariable Long id,
                                                              @RequestParam(defaultValue = "1") @Min(1) long pageNum,
                                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) long pageSize) {
        return R.ok(adminService.commissions(id, pageNum, pageSize));
    }

    @Operation(summary = "提现申请列表（关键字：手机号 / 用户名）")
    @GetMapping("/withdrawals")
    public R<PageResult<DistAdminService.WithdrawalVO>> withdrawals(@Valid WithdrawalQuery query) {
        return R.ok(adminService.withdrawals(query));
    }

    @Operation(summary = "待审核的提现数（菜单角标）")
    @GetMapping("/withdrawals/pending-count")
    public R<Long> pending() {
        return R.ok(adminService.pendingWithdrawals());
    }

    @Operation(summary = "线下转账后标记已打款（备注填转账方式 / 单号）")
    @PostMapping("/withdrawals/{id}/paid")
    public R<Void> paid(@PathVariable Long id, @Valid @RequestBody(required = false) PaidReq req) {
        adminService.markPaid(StpAdminUtil.adminId(), id, req == null ? null : req.note());
        return R.ok();
    }

    @Operation(summary = "拒绝提现（理由用户可见，金额回到余额）")
    @PostMapping("/withdrawals/{id}/reject")
    public R<Void> reject(@PathVariable Long id, @Valid @RequestBody RejectReq req) {
        adminService.reject(StpAdminUtil.adminId(), id, req.reason());
        return R.ok();
    }
}
