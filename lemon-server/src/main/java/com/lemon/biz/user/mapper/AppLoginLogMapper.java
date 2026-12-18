package com.lemon.biz.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lemon.biz.user.login.AppLoginLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AppLoginLogMapper extends BaseMapper<AppLoginLog> {
}
