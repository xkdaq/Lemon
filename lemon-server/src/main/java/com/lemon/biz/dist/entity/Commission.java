package com.lemon.biz.dist.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lemon.common.BaseEntity;
import java.math.BigDecimal;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 分成：一笔订单一条（order_id 唯一）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`commission`")
public class Commission extends BaseEntity {

    public static final int VALID = 1;
    public static final int REVERSED = 2;

    private Long distributorUserId;

    private Long orderId;

    private Long buyerUserId;

    /** 订单实付（分） */
    private Integer orderAmount;

    /** 当时的分成比例（%） */
    private BigDecimal ratio;

    /** 分成（分） */
    private Integer amount;

    /** 退款扣回（分） */
    private Integer reversedAmount;

    /** 1 有效 2 已全部扣回 */
    private Integer status;
}
