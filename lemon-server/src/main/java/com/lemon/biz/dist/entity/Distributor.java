package com.lemon.biz.dist.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lemon.common.BaseEntity;
import java.math.BigDecimal;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 分销用户：后台指定，带分成比例和邀请码
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`distributor`")
public class Distributor extends BaseEntity {

    public static final int ON = 1;
    public static final int OFF = 0;

    private Long userId;

    private String inviteCode;

    /** 分成比例（%） */
    private BigDecimal ratio;

    /** 1 启用 0 停用 */
    private Integer status;

    private String remark;

    private Long adminId;

    /** 上次提现的收款信息：1 微信 2 支付宝 */
    private Integer payeeMethod;

    private String payeeAccount;

    private String payeeName;

    private String payeeQrcode;

    public boolean active() {
        return status != null && status == ON;
    }
}
