package com.lemon.biz.miniapp.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 小程序勾选显示的模块 */
@Data
@TableName("`mini_app_module`")
public class MiniAppModule {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long appId;

    private Long moduleId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
