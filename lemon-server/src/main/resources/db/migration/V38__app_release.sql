-- 发布记录：每个小程序（含网页端）、管理后台、后端的每次提审 / 发布登记一条，后台看「各端当前线上是哪个版本」。
-- 当前线上 = 该端状态为「已发布」、发布时间最新的一条；回退时把它改成「已回退」，上一条已发布的自动变回线上。
CREATE TABLE `app_release` (
  `id`           BIGINT        NOT NULL AUTO_INCREMENT,
  `target`       VARCHAR(16)   NOT NULL COMMENT 'app 小程序或网页端（看 app_id） / admin 管理后台 / server 后端',
  `app_id`       BIGINT        NULL COMMENT 'mini_app.id（target = app 时）',
  `version`      VARCHAR(32)   NOT NULL COMMENT '版本号，如 1.2.0',
  `commit_hash`  VARCHAR(40)   NULL COMMENT '对应的 git 提交',
  `content`      VARCHAR(1000) NULL COMMENT '更新内容',
  `status`       TINYINT       NOT NULL COMMENT '1 审核中 2 审核通过待发布 3 已发布 4 审核未通过 5 已撤回 6 已回退',
  `submitted_at` DATETIME      NULL COMMENT '提审时间（小程序）',
  `reviewed_at`  DATETIME      NULL COMMENT '审核结果时间（小程序）',
  `released_at`  DATETIME      NULL COMMENT '发布时间',
  `remark`       VARCHAR(500)  NULL COMMENT '备注，如未通过原因',
  `admin_id`     BIGINT        NULL COMMENT '登记人',
  `deleted`      TINYINT       NOT NULL DEFAULT 0,
  `created_at`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_target` (`target`, `app_id`, `status`, `released_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='发布记录';
