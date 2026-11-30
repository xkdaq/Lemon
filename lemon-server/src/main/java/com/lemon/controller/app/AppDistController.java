package com.lemon.controller.app;

import com.lemon.biz.dist.entity.Withdrawal;
import com.lemon.biz.dist.service.DistQrcodeService;
import com.lemon.biz.dist.service.DistService;
import com.lemon.biz.file.FileService;
import com.lemon.common.BizException;
import com.lemon.common.PageResult;
import com.lemon.common.R;
import com.lemon.security.StpAppUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 用户端分销中心：只有后台设置为分销用户（且启用）的用户能用。规则见 docs/分销.md
 */
@Tag(name = "用户端-分销")
@Validated
@RestController
@RequestMapping("/api/app/dist")
@RequiredArgsConstructor
public class AppDistController {

    private static final int DAILY_UPLOADS = 20;

    private final DistService distService;
    private final DistQrcodeService qrcodeService;
    private final FileService fileService;
    private final StringRedisTemplate redis;

    /** amount 单位分；method 1 微信 2 支付宝；qrcodeUrl 收款码（先调 /payee-image 上传） */
    public record WithdrawReq(@NotNull @Min(1) Integer amount, @NotNull Integer method,
                              @Size(max = 64) String account, @Size(max = 32) String realName,
                              @Size(max = 255) String qrcodeUrl) {
    }

    public record UploadResp(String url) {
    }

    @Operation(summary = "分销中心首页：邀请码、比例、余额等；不是分销用户时 data 为空（前端据此隐藏入口）")
    @GetMapping("/me")
    public R<DistService.Me> me() {
        return R.ok(distService.me(StpAppUtil.userId()));
    }

    @Operation(summary = "我的分成记录")
    @GetMapping("/commissions")
    public R<PageResult<DistService.CommissionVO>> commissions(@RequestParam(defaultValue = "1") @Min(1) long pageNum,
                                                              @RequestParam(defaultValue = "20") @Min(1) @Max(50) long pageSize) {
        Long uid = distService.requireActive(StpAppUtil.userId()).getUserId();
        return R.ok(distService.commissions(uid, pageNum, pageSize));
    }

    @Operation(summary = "我邀请的用户（昵称、打码手机号）")
    @GetMapping("/invitees")
    public R<PageResult<DistService.InviteeVO>> invitees(@RequestParam(defaultValue = "1") @Min(1) long pageNum,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(50) long pageSize) {
        Long uid = distService.requireActive(StpAppUtil.userId()).getUserId();
        return R.ok(distService.invitees(uid, pageNum, pageSize, true));
    }

    @Operation(summary = "我的提现记录")
    @GetMapping("/withdrawals")
    public R<PageResult<Withdrawal>> withdrawals(@RequestParam(defaultValue = "1") @Min(1) long pageNum,
                                                @RequestParam(defaultValue = "20") @Min(1) @Max(50) long pageSize) {
        Long uid = distService.requireActive(StpAppUtil.userId()).getUserId();
        return R.ok(distService.withdrawals(uid, pageNum, pageSize));
    }

    @Operation(summary = "申请提现（金额单位分，管理员线下转账后标记已打款）")
    @PostMapping("/withdrawals")
    public R<Long> withdraw(@Valid @RequestBody WithdrawReq req) {
        return R.ok(distService.applyWithdraw(StpAppUtil.userId(), req.amount(), req.method(), req.account(),
                req.realName(), req.qrcodeUrl()));
    }

    @Operation(summary = "专属小程序码（扫码打开首页并带上邀请码）；env：release / trial / develop")
    @GetMapping("/qrcode")
    public ResponseEntity<byte[]> qrcode(@RequestParam(defaultValue = "release") String env) {
        String code = distService.requireActive(StpAppUtil.userId()).getInviteCode();
        byte[] img = qrcodeService.qrcode(code, env);
        boolean png = img.length > 4 && (img[0] & 0xff) == 0x89 && img[1] == 'P';
        return ResponseEntity.ok().contentType(png ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate()).body(img);
    }

    @Operation(summary = "上传收款码图片，返回地址")
    @PostMapping(value = "/payee-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<UploadResp> uploadPayee(@RequestParam("file") MultipartFile file) {
        Long uid = distService.requireActive(StpAppUtil.userId()).getUserId();
        String key = "dist:upload:" + uid + ":" + LocalDate.now();
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1) {
            redis.expire(key, Duration.ofDays(1));
        }
        BizException.throwIf(n != null && n > DAILY_UPLOADS, "今天上传的图片太多了，明天再试");
        return R.ok(new UploadResp(fileService.uploadImage(file, "payee")));
    }
}
