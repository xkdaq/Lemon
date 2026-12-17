package com.lemon.biz.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lemon.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 解析：每题一条，所有用户共用；管理员可修改、重新生成
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`ai_analysis`")
public class AiAnalysis extends BaseEntity {

    public static final int SOURCE_AI = 1;
    public static final int SOURCE_EDITED = 2;

    private Long questionId;

    /** 题目所在题库（冗余，后台筛选用） */
    private Long bankId;

    /** 纯文本，换行分段 */
    private String content;

    private String model;

    /** 1 AI 生成 2 管理员修改过 */
    private Integer source;

    /** AI 认为标准答案可能有误（不展示给用户） */
    private Integer doubt;

    private Long editedBy;

    private Integer viewCount;
}
