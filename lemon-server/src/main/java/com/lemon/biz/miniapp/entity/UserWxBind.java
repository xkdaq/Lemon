package com.lemon.biz.miniapp.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lemon.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 用户在某个小程序里绑定的微信：同一个人在不同小程序 openid 不同，各绑一条 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("`user_wx_bind`")
public class UserWxBind extends BaseEntity {

    private Long userId;

    private String appid;

    private String openid;

    private String unionid;
}
