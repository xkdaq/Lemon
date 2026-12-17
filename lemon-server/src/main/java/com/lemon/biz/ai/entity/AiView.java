package com.lemon.biz.ai.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 用户打开一次 AI 解析
 */
@Data
@TableName("`ai_view`")
public class AiView {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long questionId;

    /** 1 直接用了缓存 0 这次需要生成 */
    private Integer cached;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
