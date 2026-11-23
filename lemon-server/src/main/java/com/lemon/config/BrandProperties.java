package com.lemon.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 品牌信息：同一套代码部署成多个品牌（考研、考公……）时，每个实例通过环境变量 BRAND_NAME 指定自己的名称。
 * 只用于服务端自己产生的文字（飞书日报、测试消息、接口文档标题）；用户端 / 管理端的品牌在构建时由 brands/ 配置包决定。
 */
@Component
public class BrandProperties {

    private final String name;

    public BrandProperties(@Value("${lemon.brand.name:柠檬题海}") String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }
}
