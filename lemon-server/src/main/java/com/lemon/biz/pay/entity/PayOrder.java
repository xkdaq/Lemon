package com.lemon.biz.pay.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.common.BaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 支付订单。套餐信息下单时快照，后台改套餐不影响已有订单。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`pay_order`")
public class PayOrder extends BaseEntity {

    public static final int PENDING = 0;
    public static final int PAID = 1;
    public static final int CLOSED = 2;
    public static final int REFUNDING = 3;
    public static final int REFUNDED = 4;

    public static final int CHANNEL_WXPAY = 1;
    public static final int CHANNEL_APPLE = 2;

    /** 业务订单号（微信 outTradeNo） */
    private String orderNo;

    private Long userId;

    private String openid;

    /** 下单的小程序 AppID：查单、退款用它的配置；老订单为空，按默认小程序处理 */
    private String appid;

    private Long moduleId;

    private Long planId;

    private String planName;

    private String wxProductId;

    /** 订单金额（分） */
    private Integer amount;

    private Integer validityType;

    private Integer validDays;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate expireDate;

    /** 下单设备：android / ios / windows / mac / devtools */
    private String platform;

    /** 0 现网 1 沙箱 */
    private Integer env;

    /** 0 待支付 1 已支付 2 已关闭 3 退款中 4 已退款 */
    private Integer status;

    /** 1 微信支付 2 苹果 */
    private Integer payChannel;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime paidAt;

    private Integer paidAmount;

    private String wxOrderNo;

    private String wxTransactionId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime accessBefore;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime accessAfter;

    /** 已退金额（分） */
    private Integer refundAmount;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime refundedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime closedAt;

    private String closeReason;

    /** 支付失败时微信返回的原始报错（wx.requestVirtualPayment 的 errMsg） */
    private String failMsg;

    /** iOS（苹果支付）订单：只能由用户向 Apple 申请退款 */
    public boolean isApple() {
        return payChannel != null ? payChannel == CHANNEL_APPLE : "ios".equals(platform);
    }
}
