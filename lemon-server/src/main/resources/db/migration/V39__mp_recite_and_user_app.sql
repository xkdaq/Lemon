-- 1. 按小程序开关底部「背诵」标签页（比如只放教招、还没有背诵资料的小程序关掉）；默认显示，和原来一样
ALTER TABLE mini_app
    ADD COLUMN mp_recite TINYINT NOT NULL DEFAULT 1 COMMENT '小程序底部显示「背诵」标签页（还要这个端有能看的背诵资料；网页端不用）' AFTER mp_ai;

-- 2. 用户从哪个端来：注册时所在的端，和最近使用的端（mini_app.id）
ALTER TABLE app_user
    ADD COLUMN register_app_id BIGINT NULL COMMENT '注册时所在的端（mini_app.id：哪个小程序或网页端）' AFTER register_from,
    ADD COLUMN last_app_id BIGINT NULL COMMENT '最近使用的端（mini_app.id）' AFTER register_app_id,
    ADD KEY idx_register_app (register_app_id);

-- 老用户按 register_from 补：这之前只有一个小程序（最早添加的那个）和网页端
UPDATE app_user SET register_app_id = (SELECT id FROM mini_app WHERE type = 2 ORDER BY id LIMIT 1)
 WHERE register_from = 1 AND register_app_id IS NULL;
UPDATE app_user SET register_app_id = (SELECT id FROM mini_app WHERE type = 1 ORDER BY id LIMIT 1)
 WHERE register_from = 2 AND register_app_id IS NULL;
