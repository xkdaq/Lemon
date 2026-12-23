package com.lemon.biz.operation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lemon.biz.operation.entity.SysConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SysConfigMapper extends BaseMapper<SysConfig> {

    /** 读值并锁住这一行（要在事务里调用），用于计数类参数的扣减 */
    @Select("SELECT config_value FROM sys_config WHERE config_key = #{key} FOR UPDATE")
    String selectValueForUpdate(@Param("key") String key);

    @Update("UPDATE sys_config SET config_value = #{value} WHERE config_key = #{key}")
    int updateValue(@Param("key") String key, @Param("value") String value);
}
