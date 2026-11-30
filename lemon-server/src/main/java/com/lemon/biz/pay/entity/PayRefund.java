package com.lemon.biz.pay.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.common.BaseEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 退款：用户申请（待审核）、后台直接发起、苹果退款（用户向 Apple 申请，微信推送结果）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`pay_refund`")
public class PayRefund extends BaseEntity {

    public static final int SOURCE_USER = 1;
    public static final int SOURCE_ADMIN = 2;
    public static final int SOURCE_APPLE = 3;

    public static final int REVIEWING = 0;
    public static final int REFUNDING = 1;
    public static final int REFUNDED = 2;
    public static final int REJECTED = 3;
    public static final int FAILED = 4;
    public static final int CANCELED = 5;

    private Long orderId;

    private Long userId;

    /** 商户退款单号（微信 refund_order_id） */
    private String refundNo;

    /** 1 用户申请 2 后台发起 3 苹果退款 */
    private Integer source;

    private String reason;

    /** 退款金额（分） */
    private Integer amount;

    /** 0 待审核 1 退款中 2 已退款 3 已拒绝 4 退款失败 5 已撤销 */
    private Integer status;

    private Long adminId;

    private String rejectReason;

    private String wxRefundId;

    private String failReason;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime reviewedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime refundedAt;
}
