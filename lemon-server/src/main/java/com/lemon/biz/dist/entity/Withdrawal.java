package com.lemon.biz.dist.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.lemon.common.BaseEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 提现申请：管理员线下转账后手动标记已打款
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`withdrawal`")
public class Withdrawal extends BaseEntity {

    public static final int REVIEWING = 0;
    public static final int PAID = 1;
    public static final int REJECTED = 2;

    public static final int METHOD_WECHAT = 1;
    public static final int METHOD_ALIPAY = 2;

    private Long distributorUserId;

    /** 提现金额（分） */
    private Integer amount;

    /** 1 微信 2 支付宝 */
    private Integer method;

    private String account;

    private String realName;

    private String qrcodeUrl;

    /** 0 待审核 1 已打款 2 已拒绝 */
    private Integer status;

    private Long adminId;

    private String rejectReason;

    private String transferNote;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime paidAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime reviewedAt;
}
