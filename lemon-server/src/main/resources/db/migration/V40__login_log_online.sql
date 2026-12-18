-- 用户登录记录：每次登录成功（密码、注册、找回密码、微信自动登录、微信手机号）一条，后台用户详情里看
CREATE TABLE `app_login_log` (
  `id`         BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`    BIGINT       NOT NULL,
  `app_id`     BIGINT       NULL COMMENT '登录时所在的端（mini_app.id）',
  `method`     TINYINT      NOT NULL COMMENT '1 密码 2 短信注册 3 找回密码 4 微信自动登录 5 微信手机号 6 微信手机号注册',
  `ip`         VARCHAR(64)  NULL,
  `platform`   VARCHAR(16)  NULL COMMENT 'ios / android / windows / mac / devtools 等',
  `os`         VARCHAR(64)  NULL COMMENT '系统和版本，如 iOS 17.2',
  `device`     VARCHAR(64)  NULL COMMENT '机型（客户端上报或从 User-Agent 解析）',
  `client`     VARCHAR(64)  NULL COMMENT '微信版本或浏览器，如 微信 8.0.47、Chrome 120',
  `user_agent` VARCHAR(512) NULL,
  `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user` (`user_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户登录记录';

-- 在线时长（秒）：登录用户两次请求间隔不超过 5 分钟就算在线，按天累计
ALTER TABLE `user_active_day`
  ADD COLUMN `online_seconds` INT NOT NULL DEFAULT 0 COMMENT '当天在线时长（秒，按请求间隔估算）';
