package com.lemon.biz.ai.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 一次 DeepSeek 调用：用量和估算费用
 */
@Data
@TableName("`ai_call_log`")
public class AiCallLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long questionId;

    /** 触发生成的用户；管理员重新生成时为空 */
    private Long userId;

    private Long adminId;

    private String model;

    private Integer success;

    private String error;

    private Integer promptHitTokens;

    private Integer promptMissTokens;

    private Integer completionTokens;

    /** 元 */
    private BigDecimal cost;

    /** 是否在 DeepSeek 高峰时段 */
    private Integer peak;

    private Integer durationMs;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
