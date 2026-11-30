-- 小程序虚拟支付：模块可以在小程序内购买（套餐 = 价格 + 有效期），订单、退款
-- 规则见 docs/支付与订单.md

ALTER TABLE `module`
  ADD COLUMN `pay_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT '1 小程序内可购买（还要求非免费、有上架套餐）' AFTER `free`;

CREATE TABLE `module_plan` (
  `id`             BIGINT       NOT NULL AUTO_INCREMENT,
  `module_id`      BIGINT       NOT NULL,
  `name`           VARCHAR(32)  NOT NULL COMMENT '套餐名，如 30 天 / 到 2027 考研结束',
  `price`          INT          NOT NULL COMMENT '价格（分），必须和微信道具价格一致',
  `validity_type`  TINYINT      NOT NULL COMMENT '1 购买后有效 N 天 2 到固定日期为止',
  `valid_days`     INT          NULL COMMENT 'validity_type=1：天数',
  `expire_date`    DATE         NULL COMMENT 'validity_type=2：到这一天 23:59:59',
  `wx_product_id`  VARCHAR(64)  NOT NULL COMMENT '微信后台「道具管理」里的道具 ID',
  `status`         TINYINT      NOT NULL DEFAULT 1 COMMENT '1 上架 0 下架',
  `sort`           INT          NOT NULL DEFAULT 0,
  `deleted`        TINYINT      NOT NULL DEFAULT 0,
  `created_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_module` (`module_id`, `status`, `sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='模块套餐';

CREATE TABLE `pay_order` (
  `id`                 BIGINT       NOT NULL AUTO_INCREMENT,
  `order_no`           VARCHAR(32)  NOT NULL COMMENT '业务订单号（微信 outTradeNo）',
  `user_id`            BIGINT       NOT NULL,
  `openid`             VARCHAR(64)  NOT NULL COMMENT '付款的微信 openid',
  `module_id`          BIGINT       NOT NULL,
  `plan_id`            BIGINT       NOT NULL,
  `plan_name`          VARCHAR(32)  NOT NULL COMMENT '下单时的套餐快照（下同）',
  `wx_product_id`      VARCHAR(64)  NOT NULL,
  `amount`             INT          NOT NULL COMMENT '订单金额（分）',
  `validity_type`      TINYINT      NOT NULL,
  `valid_days`         INT          NULL,
  `expire_date`        DATE         NULL,
  `platform`           VARCHAR(16)  NULL COMMENT '下单设备：android / ios / windows / mac / devtools',
  `env`                TINYINT      NOT NULL DEFAULT 0 COMMENT '0 现网 1 沙箱',
  `status`             TINYINT      NOT NULL DEFAULT 0 COMMENT '0 待支付 1 已支付 2 已关闭 3 退款中 4 已退款',
  `pay_channel`        TINYINT      NULL COMMENT '1 微信支付 2 苹果',
  `paid_at`            DATETIME     NULL,
  `paid_amount`        INT          NULL COMMENT '实付（分）',
  `wx_order_no`        VARCHAR(64)  NULL COMMENT '微信侧单号 / 微信支付商户单号',
  `wx_transaction_id`  VARCHAR(64)  NULL COMMENT '微信支付交易单号',
  `access_before`      DATETIME     NULL COMMENT '开通前该模块的到期时间',
  `access_after`       DATETIME     NULL COMMENT '开通后该模块的到期时间',
  `refund_amount`      INT          NOT NULL DEFAULT 0 COMMENT '已退金额（分）',
  `refunded_at`        DATETIME     NULL,
  `closed_at`          DATETIME     NULL,
  `close_reason`       VARCHAR(64)  NULL,
  `created_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  KEY `idx_user` (`user_id`, `id`),
  KEY `idx_status` (`status`, `created_at`),
  KEY `idx_paid` (`paid_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='支付订单';

CREATE TABLE `pay_refund` (
  `id`             BIGINT        NOT NULL AUTO_INCREMENT,
  `order_id`       BIGINT        NOT NULL,
  `user_id`        BIGINT        NOT NULL,
  `refund_no`      VARCHAR(32)   NOT NULL COMMENT '商户退款单号（微信 refund_order_id）',
  `source`         TINYINT       NOT NULL COMMENT '1 用户申请 2 后台发起 3 苹果退款',
  `reason`         VARCHAR(255)  NULL COMMENT '用户填写的退款原因 / 后台备注',
  `amount`         INT           NOT NULL COMMENT '退款金额（分）',
  `status`         TINYINT       NOT NULL COMMENT '0 待审核 1 退款中 2 已退款 3 已拒绝 4 退款失败 5 已撤销',
  `admin_id`       BIGINT        NULL COMMENT '审核 / 发起的管理员',
  `reject_reason`  VARCHAR(255)  NULL,
  `wx_refund_id`   VARCHAR(64)   NULL,
  `fail_reason`    VARCHAR(255)  NULL,
  `reviewed_at`    DATETIME      NULL,
  `refunded_at`    DATETIME      NULL,
  `created_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refund_no` (`refund_no`),
  KEY `idx_order` (`order_id`),
  KEY `idx_status` (`status`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='退款';

ALTER TABLE `module_access_log`
  ADD COLUMN `order_id` BIGINT NULL COMMENT 'source=6/7：对应的订单' AFTER `code_id`,
  MODIFY COLUMN `source` TINYINT NOT NULL COMMENT '1 激活码 2 后台开通 / 延长 3 后台取消 4 老系统赠送 5 注册赠送 6 购买 7 退款收回';

INSERT INTO `sys_config` (`config_key`, `config_value`, `remark`) VALUES
  ('app.mp_pay', '0', '小程序显示购买入口（1 显示 / 0 隐藏；网页端不能购买）'),
  ('app.refund_days', '7', '支付后多少天内可以申请退款（0 = 不开放用户申请，只能后台退款）'),
  ('wx.xpay_offer_id', '', '虚拟支付 OfferID（小程序后台 → 虚拟支付 → 基本配置）'),
  ('wx.xpay_app_key', '', '虚拟支付现网 AppKey（只显示后 4 位，填新值覆盖）'),
  ('wx.xpay_sandbox_app_key', '', '虚拟支付沙箱 AppKey（只显示后 4 位；只有开发版 / 体验版能用沙箱）'),
  ('wx.xpay_env', '0', '虚拟支付环境：0 现网 / 1 沙箱（沙箱只在开发版 / 体验版能用，正式版必须是 0）'),
  ('wx.msg_token', '', '小程序消息推送 Token（小程序后台 → 开发管理 → 消息推送，两边填一样的）'),
  ('wx.msg_aes_key', '', '小程序消息推送 EncodingAESKey（43 位，只显示后 4 位；明文模式可不填）');

INSERT INTO `app_document` (`doc_key`, `title`, `content`) VALUES
('purchase', '购买须知', '1. 购买的是题库模块的使用权限，属于虚拟商品，支付成功后立即开通，在有效期内可以使用该模块下的全部题库和功能。
2. 有效期按所购套餐计算：「N 天」套餐从购买时起算，模块未到期时续费会在原到期时间上顺延；「到某日」套餐在该日 23:59:59 到期。
3. 使用安卓等设备购买的订单，支付后 7 天内可以在「我的 → 我的订单」申请退款，审核通过后原路退回，并收回该订单开通的有效期。
4. 使用 iPhone 购买的订单通过 Apple 支付，退款需向 Apple 申请，我们无法直接退款。
5. 购买前可以先免费试做每个章节的前几题，确认适合再购买。
6. 如有问题，请在「设置 → 联系客服」联系我们。');
