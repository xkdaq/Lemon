package com.lemon.biz.miniapp.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lemon.biz.miniapp.entity.UserWxBind;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserWxBindMapper extends BaseMapper<UserWxBind> {

    /** 升级时把 app_user 上原来绑的微信搬到指定小程序下（已有的跳过） */
    @Insert("INSERT IGNORE INTO user_wx_bind (user_id, appid, openid, unionid) "
            + "SELECT id, #{appid}, openid, unionid FROM app_user WHERE openid IS NOT NULL AND openid <> '' AND deleted = 0")
    int copyFromAppUser(@Param("appid") String appid);
}
