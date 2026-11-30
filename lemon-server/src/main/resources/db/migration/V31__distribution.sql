-- 分销（一级）：后台指定分销用户和分成比例；通过分销用户的邀请注册的新用户，以后在小程序购买，按实付金额给分销用户分成；
-- 分成可申请提现，管理员线下转账后手动标记。规则见 docs/分销.md

CREATE TABLE `distributor` (
  `id`              BIGINT        NOT NULL AUTO_INCREMENT,
  `user_id`         BIGINT        NOT NULL,
  `invite_code`     VARCHAR(16)   NOT NULL COMMENT '邀请码（大写字母数字，去掉易混字符）',
  `ratio`           DECIMAL(5,2)  NOT NULL COMMENT '分成比例（%）',
  `status`          TINYINT       NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用（停用后不再产生新分成、看不到分销中心）',
  `remark`          VARCHAR(255)  NULL,
  `admin_id`        BIGINT        NULL COMMENT '设置的管理员',
  `payee_method`    TINYINT       NULL COMMENT '上次提现的收款方式：1 微信 2 支付宝（下次自动带出）',
  `payee_account`   VARCHAR(64)   NULL,
  `payee_name`      VARCHAR(32)   NULL,
  `payee_qrcode`    VARCHAR(255)  NULL,
  `created_at`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user` (`user_id`),
  UNIQUE KEY `uk_code` (`invite_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分销用户';

ALTER TABLE `app_user`
  ADD COLUMN `inviter_id` BIGINT NULL COMMENT '注册时绑定的邀请人（分销用户的 user_id），绑定后不变' AFTER `register_from`,
  ADD COLUMN `invited_at` DATETIME NULL COMMENT '绑定邀请人的时间' AFTER `inviter_id`,
  ADD KEY `idx_inviter` (`inviter_id`);

CREATE TABLE `commission` (
  `id`                    BIGINT        NOT NULL AUTO_INCREMENT,
  `distributor_user_id`   BIGINT        NOT NULL,
  `order_id`              BIGINT        NOT NULL,
  `buyer_user_id`         BIGINT        NOT NULL,
  `order_amount`          INT           NOT NULL COMMENT '订单实付（分）',
  `ratio`                 DECIMAL(5,2)  NOT NULL COMMENT '当时的分成比例（%）',
  `amount`                INT           NOT NULL COMMENT '分成（分，向下取整）',
  `reversed_amount`       INT           NOT NULL DEFAULT 0 COMMENT '退款扣回（分）',
  `status`                TINYINT       NOT NULL DEFAULT 1 COMMENT '1 有效 2 已全部扣回',
  `created_at`            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order` (`order_id`),
  KEY `idx_distributor` (`distributor_user_id`, `id`),
  KEY `idx_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分销分成';

CREATE TABLE `withdrawal` (
  `id`                    BIGINT        NOT NULL AUTO_INCREMENT,
  `distributor_user_id`   BIGINT        NOT NULL,
  `amount`                INT           NOT NULL COMMENT '提现金额（分）',
  `method`                TINYINT       NOT NULL COMMENT '1 微信 2 支付宝',
  `account`               VARCHAR(64)   NOT NULL COMMENT '微信号 / 支付宝账号',
  `real_name`             VARCHAR(32)   NULL COMMENT '收款人实名（支付宝必填）',
  `qrcode_url`            VARCHAR(255)  NULL COMMENT '收款码图片',
  `status`                TINYINT       NOT NULL DEFAULT 0 COMMENT '0 待审核 1 已打款 2 已拒绝',
  `admin_id`              BIGINT        NULL,
  `reject_reason`         VARCHAR(255)  NULL,
  `transfer_note`         VARCHAR(255)  NULL COMMENT '管理员备注，如转账方式 / 单号',
  `paid_at`               DATETIME      NULL,
  `reviewed_at`           DATETIME      NULL,
  `created_at`            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_distributor` (`distributor_user_id`, `id`),
  KEY `idx_status` (`status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分销提现';

INSERT INTO `sys_config` (`config_key`, `config_value`, `remark`) VALUES
  ('dist.min_withdraw', '10', '分销最低提现金额（元）');
