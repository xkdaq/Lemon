package com.lemon.controller.admin;

import com.lemon.biz.pay.service.ModulePlanService;
import com.lemon.biz.pay.service.ModulePlanService.PlanSave;
import com.lemon.biz.pay.service.PayAdminService;
import com.lemon.biz.pay.service.PayAdminService.OrderQuery;
import com.lemon.biz.pay.service.PayAdminService.RefundQuery;
import com.lemon.biz.pay.service.PayOrderService;
import com.lemon.biz.pay.service.RefundService;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.common.BizException;
import com.lemon.common.PageResult;
import com.lemon.common.R;
import com.lemon.security.StpAdminUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模块套餐、订单、退款。仅超级管理员（WebConfig 路由鉴权）。
 */
@Tag(name = "管理端-购买与订单")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminPayController {

    private final ModulePlanService planService;
    private final PayAdminService adminService;
    private final PayOrderService orderService;
    private final RefundService refundService;
    private final PayOrderMapper orderMapper;

    public record PayEnabledReq(@NotNull Boolean enabled) {
    }

    /** amount：退款金额（分），不传退剩余全部 */
    public record RefundReq(Integer amount, @Size(max = 200) String remark) {
    }

    public record ApproveReq(Integer amount) {
    }

    public record RejectReq(@Size(max = 200) String reason) {
    }

    // -------- 套餐 --------

    @Operation(summary = "模块的购买设置和套餐（含已售数）")
    @GetMapping("/modules/{moduleId}/plans")
    public R<ModulePlanService.AdminPlans> plans(@PathVariable Long moduleId) {
        return R.ok(planService.adminPlans(moduleId));
    }

    @Operation(summary = "新增套餐（价格单位：分，必须和微信道具价格一致）")
    @PostMapping("/modules/{moduleId}/plans")
    public R<Long> createPlan(@PathVariable Long moduleId, @Valid @RequestBody PlanSave req) {
        return R.ok(planService.create(moduleId, req));
    }

    @Operation(summary = "修改套餐（已下的订单不受影响）")
    @PutMapping("/plans/{id}")
    public R<Void> updatePlan(@PathVariable Long id, @Valid @RequestBody PlanSave req) {
        planService.update(id, req);
        return R.ok();
    }

    @Operation(summary = "删除套餐")
    @DeleteMapping("/plans/{id}")
    public R<Void> deletePlan(@PathVariable Long id) {
        planService.delete(id);
        return R.ok();
    }

    @Operation(summary = "开启 / 关闭模块购买")
    @PutMapping("/modules/{moduleId}/pay-enabled")
    public R<Void> payEnabled(@PathVariable Long moduleId, @Valid @RequestBody PayEnabledReq req) {
        planService.setPayEnabled(moduleId, req.enabled());
        return R.ok();
    }

    // -------- 订单 --------

    @Operation(summary = "订单列表（关键字：订单号 / 微信单号 / 交易单号 / 手机号 / 用户名）")
    @GetMapping("/orders")
    public R<PageResult<PayAdminService.OrderVO>> orders(@Valid OrderQuery query) {
        return R.ok(adminService.pageOrders(query));
    }

    @Operation(summary = "收款汇总：今日 / 昨日 / 本月（金额单位：分）、本月限额、待审核退款数")
    @GetMapping("/orders/summary")
    public R<PayAdminService.Summary> summary() {
        return R.ok(adminService.summary());
    }

    @Operation(summary = "导出订单 CSV（按当前筛选条件）")
    @GetMapping("/orders/export")
    public ResponseEntity<byte[]> export(@Valid OrderQuery query) {
        String name = "订单-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .body(adminService.exportOrders(query));
    }

    @Operation(summary = "订单详情（含退款记录）")
    @GetMapping("/orders/{id}")
    public R<PayAdminService.OrderDetail> order(@PathVariable Long id) {
        return R.ok(adminService.detail(id));
    }

    @Operation(summary = "向微信同步订单状态（待支付的单已付款则补发货）")
    @PostMapping("/orders/{id}/sync")
    public R<PayAdminService.OrderDetail> sync(@PathVariable Long id) {
        var o = BizException.notNull(orderMapper.selectById(id), "订单不存在");
        orderService.sync(o);
        return R.ok(adminService.detail(id));
    }

    @Operation(summary = "后台直接发起退款（苹果支付的订单不能退）")
    @PostMapping("/orders/{id}/refund")
    public R<Void> refund(@PathVariable Long id, @Valid @RequestBody RefundReq req) {
        refundService.adminRefund(StpAdminUtil.adminId(), id, req.amount(), req.remark());
        return R.ok();
    }

    // -------- 退款申请 --------

    @Operation(summary = "退款列表（关键字：订单号 / 退款单号 / 手机号 / 用户名）")
    @GetMapping("/refunds")
    public R<PageResult<PayAdminService.RefundVO>> refunds(@Valid RefundQuery query) {
        return R.ok(adminService.pageRefunds(query));
    }

    @Operation(summary = "待审核的退款申请数（菜单角标）")
    @GetMapping("/refunds/pending-count")
    public R<Long> pendingCount() {
        return R.ok(adminService.pendingRefunds());
    }

    @Operation(summary = "同意退款申请：调微信退款（amount 单位分，不传退全部）")
    @PostMapping("/refunds/{id}/approve")
    public R<Void> approve(@PathVariable Long id, @Valid @RequestBody(required = false) ApproveReq req) {
        refundService.approve(StpAdminUtil.adminId(), id, req == null ? null : req.amount());
        return R.ok();
    }

    @Operation(summary = "拒绝退款申请（理由用户可见）")
    @PostMapping("/refunds/{id}/reject")
    public R<Void> reject(@PathVariable Long id, @Valid @RequestBody RejectReq req) {
        refundService.reject(StpAdminUtil.adminId(), id, req.reason());
        return R.ok();
    }
}
