-- AI 解析：用户做完选择题后点「AI解析」，调用 DeepSeek 生成本题解析。
-- 同一道题只生成一次（ai_analysis 缓存），所有用户看到的一样，管理员可以修改；按题库开关。

ALTER TABLE `question_bank`
    ADD COLUMN `ai_analysis` TINYINT NOT NULL DEFAULT 0 COMMENT '用户端显示「AI解析」（1 显示 0 不显示）' AFTER `status`;

-- 每道题一条：第一次有人点「AI解析」时生成；管理员修改或重新生成后覆盖
CREATE TABLE `ai_analysis` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `question_id` BIGINT       NOT NULL,
  `bank_id`     BIGINT       NULL COMMENT '题目所在题库（冗余，后台筛选用）',
  `content`     TEXT         NOT NULL COMMENT '解析内容（纯文本，换行分段）',
  `model`       VARCHAR(64)  NULL COMMENT '生成用的模型',
  `source`      TINYINT      NOT NULL DEFAULT 1 COMMENT '1 AI 生成 2 管理员修改过',
  `doubt`       TINYINT      NOT NULL DEFAULT 0 COMMENT 'AI 认为标准答案可能有误（不展示给用户，后台核对用）',
  `edited_by`   BIGINT       NULL COMMENT '最后修改的管理员',
  `view_count`  INT          NOT NULL DEFAULT 0 COMMENT '用户查看次数',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_question` (`question_id`),
  KEY `idx_bank` (`bank_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 解析（每题一条，所有用户共用）';

-- 每次调用 DeepSeek 一条：用量和费用（统计用）
CREATE TABLE `ai_call_log` (
  `id`                BIGINT        NOT NULL AUTO_INCREMENT,
  `question_id`       BIGINT        NOT NULL,
  `user_id`           BIGINT        NULL COMMENT '触发生成的用户（管理员重新生成时为空）',
  `admin_id`          BIGINT        NULL COMMENT '管理员重新生成时的管理员',
  `model`             VARCHAR(64)   NOT NULL,
  `success`           TINYINT       NOT NULL COMMENT '1 成功 0 失败',
  `error`             VARCHAR(255)  NULL,
  `prompt_hit_tokens` INT           NOT NULL DEFAULT 0 COMMENT '输入（缓存命中）',
  `prompt_miss_tokens` INT          NOT NULL DEFAULT 0 COMMENT '输入（缓存未命中）',
  `completion_tokens` INT           NOT NULL DEFAULT 0 COMMENT '输出',
  `cost`              DECIMAL(12,6) NOT NULL DEFAULT 0 COMMENT '按系统参数里的单价估算的费用（元）',
  `peak`              TINYINT       NOT NULL DEFAULT 0 COMMENT '是否在 DeepSeek 高峰时段（按高峰价计费）',
  `duration_ms`       INT           NOT NULL DEFAULT 0,
  `created_at`        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 调用记录';

-- 用户每次打开 AI 解析一条（统计查看次数、缓存命中；每人每天限额）
CREATE TABLE `ai_view` (
  `id`          BIGINT   NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT   NOT NULL,
  `question_id` BIGINT   NOT NULL,
  `cached`      TINYINT  NOT NULL COMMENT '1 直接用了缓存 0 这次需要生成（或正在生成）',
  `created_at`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_time` (`user_id`, `created_at`),
  KEY `idx_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 解析查看记录';

INSERT INTO `sys_config` (`config_key`, `config_value`, `remark`) VALUES
  ('ai.deepseek_api_key', '', 'DeepSeek API Key（platform.deepseek.com 创建）；留空 = 关闭 AI 解析'),
  ('ai.model', 'deepseek-flash', 'AI 解析用的 DeepSeek 模型（deepseek-flash 快且便宜；deepseek-v4-pro 更强但贵 4 倍多）'),
  ('ai.daily_limit', '50', '每个用户每天最多查看多少道题的 AI 解析（同一题重复看不算）；0 = 不限'),
  ('ai.price_input_hit', '0.04', 'DeepSeek 单价：输入（缓存命中），元 / 百万 tokens，填高峰价；空闲时段按一半计算'),
  ('ai.price_input_miss', '2', 'DeepSeek 单价：输入（缓存未命中），元 / 百万 tokens，填高峰价；空闲时段按一半计算'),
  ('ai.price_output', '8', 'DeepSeek 单价：输出，元 / 百万 tokens，填高峰价；空闲时段按一半计算');
