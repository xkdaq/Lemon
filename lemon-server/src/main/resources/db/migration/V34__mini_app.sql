-- 一套后台支持多个小程序：每个小程序一份微信配置（登录、虚拟支付、消息推送），并可分别设置显示哪些模块。
-- 网页端也算一个「端」（type = 2，只有一条），只用来设置显示哪些模块。
-- 原来系统参数里的 wx.* 配置由后端启动时（MiniAppBootstrap）搬到这里，同时把已绑定的微信搬到 user_wx_bind。
CREATE TABLE `mini_app` (
  `id`                   BIGINT       NOT NULL AUTO_INCREMENT,
  `name`                 VARCHAR(32)  NOT NULL COMMENT '后台显示的名称',
  `type`                 TINYINT      NOT NULL DEFAULT 1 COMMENT '1 微信小程序 2 网页端',
  `appid`                VARCHAR(32)  NULL COMMENT '小程序 AppID（网页端为空）',
  `secret`               VARCHAR(64)  NULL COMMENT '小程序 AppSecret',
  `xpay_offer_id`        VARCHAR(32)  NULL COMMENT '虚拟支付 OfferID',
  `xpay_app_key`         VARCHAR(64)  NULL COMMENT '虚拟支付现网 AppKey',
  `xpay_sandbox_app_key` VARCHAR(64)  NULL COMMENT '虚拟支付沙箱 AppKey',
  `xpay_env`             TINYINT      NOT NULL DEFAULT 0 COMMENT '虚拟支付环境：0 现网 1 沙箱',
  `msg_token`            VARCHAR(32)  NULL COMMENT '消息推送 Token',
  `msg_aes_key`          VARCHAR(64)  NULL COMMENT '消息推送 EncodingAESKey',
  `all_modules`          TINYINT      NOT NULL DEFAULT 1 COMMENT '1 显示全部上架模块 0 只显示勾选的模块',
  `sort`                 INT          NOT NULL DEFAULT 0,
  `created_at`           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_appid` (`appid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='小程序 / 网页端';

CREATE TABLE `mini_app_module` (
  `id`         BIGINT   NOT NULL AUTO_INCREMENT,
  `app_id`     BIGINT   NOT NULL COMMENT 'mini_app.id',
  `module_id`  BIGINT   NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_app_module` (`app_id`, `module_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='小程序显示的模块（mini_app.all_modules = 0 时生效）';

-- 同一个人在不同小程序里 openid 不同：每个小程序各绑一条，互不覆盖
CREATE TABLE `user_wx_bind` (
  `id`         BIGINT      NOT NULL AUTO_INCREMENT,
  `user_id`    BIGINT      NOT NULL,
  `appid`      VARCHAR(32) NOT NULL COMMENT '小程序 AppID（本地 mock 时可能为空串）',
  `openid`     VARCHAR(64) NOT NULL,
  `unionid`    VARCHAR(64) NULL,
  `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_app_openid` (`appid`, `openid`),
  UNIQUE KEY `uk_user_app` (`user_id`, `appid`),
  KEY `idx_unionid` (`unionid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户绑定的小程序微信';

ALTER TABLE `pay_order`
  ADD COLUMN `appid` VARCHAR(32) NULL COMMENT '下单的小程序 AppID（查单、退款用它的配置；为空 = 默认小程序）' AFTER `openid`;

INSERT INTO `mini_app` (`name`, `type`, `all_modules`, `sort`) VALUES ('网页端', 2, 1, 0);
