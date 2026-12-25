package com.lemon.controller.app;

import com.lemon.biz.pay.service.AppOrderService;
import com.lemon.biz.pay.service.AppOrderService.OrderVO;
import com.lemon.biz.pay.service.ModulePlanService;
import com.lemon.biz.pay.service.PayOrderService;
import com.lemon.biz.pay.service.RefundService;
import com.lemon.common.PageResult;
import com.lemon.common.R;
import com.lemon.security.StpAppUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户端购买：套餐、下单（小程序虚拟支付）、我的订单、申请退款。规则见 docs/支付与订单.md
 */
@Tag(name = "用户端-购买与订单")
@Validated
@RestController
@RequestMapping("/api/app")
@RequiredArgsConstructor
public class AppPayController {

    private final ModulePlanService planService;
    private final PayOrderService orderService;
    private final AppOrderService appOrderService;
    private final RefundService refundService;

    /** platform：wx.getDeviceInfo().platform（android / ios / windows / mac / devtools） */
    public record CreateReq(@NotNull Long planId, @NotBlank(message = "请重新打开小程序后再试") @Size(max = 128) String wxCode,
                            @Size(max = 32) String platform) {
    }

    public record RefundReq(@NotBlank(message = "请填写退款原因") @Size(max = 200, message = "退款原因最多 200 字") String reason) {
    }

    @Operation(summary = "模块的可购买套餐（免登录；登录后带当前到期时间和每个套餐买后的到期时间）")
    @GetMapping("/modules/{moduleId}/plans")
    public R<ModulePlanService.AppPlans> plans(@PathVariable Long moduleId) {
        return R.ok(planService.appPlans(moduleId, StpAppUtil.userIdOrNull()));
    }

    @Operation(summary = "下单：返回 wx.requestVirtualPayment 的参数（payParams.mock = true 时为开发环境，改调模拟支付）")
    @PostMapping("/orders")
    public R<PayOrderService.CreateResp> create(@Valid @RequestBody CreateReq req) {
        return R.ok(orderService.create(StpAppUtil.userId(), req.planId(), req.wxCode(), req.platform()));
    }

    @Operation(summary = "我的订单（不含已关闭的未支付单）；tab：all 全部、pending 待支付、paid 已支付、refund 退款")
    @GetMapping("/orders")
    public R<PageResult<OrderVO>> orders(@RequestParam(required = false) @Size(max = 16) String tab,
                                        @RequestParam(defaultValue = "1") @Min(1) long pageNum,
                                        @RequestParam(defaultValue = "20") @Min(1) @Max(50) long pageSize) {
        return R.ok(appOrderService.page(StpAppUtil.userId(), tab, pageNum, pageSize));
    }

    public record CloseReq(Integer errCode, String errMsg) {
    }

    @Operation(summary = "取消支付或支付失败后关闭这笔待支付的单（errCode、errMsg 是 wx.requestVirtualPayment 返回的，取消时不传）")
    @PostMapping("/orders/{orderNo}/close")
    public R<Void> close(@PathVariable String orderNo, @RequestBody(required = false) CloseReq req) {
        appOrderService.close(StpAppUtil.userId(), orderNo, req == null ? null : req.errCode(), req == null ? null : req.errMsg());
        return R.ok();
    }

    @Operation(summary = "订单详情；sync=true 时待支付的单先向微信查一次（支付后轮询用）")
    @GetMapping("/orders/{orderNo}")
    public R<OrderVO> order(@PathVariable String orderNo, @RequestParam(defaultValue = "false") boolean sync) {
        return R.ok(appOrderService.detail(StpAppUtil.userId(), orderNo, sync));
    }

    @Operation(summary = "申请退款（支付后 N 天内，苹果支付的订单不能申请）")
    @PostMapping("/orders/{orderNo}/refund")
    public R<Void> refund(@PathVariable String orderNo, @Valid @RequestBody RefundReq req) {
        refundService.apply(StpAppUtil.userId(), orderNo, req.reason());
        return R.ok();
    }

    @Operation(summary = "撤销待审核的退款申请")
    @PostMapping("/orders/{orderNo}/refund/cancel")
    public R<Void> cancelRefund(@PathVariable String orderNo) {
        refundService.cancel(StpAppUtil.userId(), orderNo);
        return R.ok();
    }

    @Operation(summary = "模拟支付成功（只在开发环境 mock 模式可用）")
    @PostMapping("/orders/{orderNo}/mock-pay")
    public R<Void> mockPay(@PathVariable String orderNo) {
        orderService.mockPay(StpAppUtil.userId(), orderNo);
        return R.ok();
    }
}
