-- 按小程序控制 AI 解析：带 AI 生成内容的版本提审可能要「深度合成」类目资质，小程序默认关着；网页端不受影响
ALTER TABLE mini_app
    ADD COLUMN mp_ai TINYINT NOT NULL DEFAULT 0 COMMENT '小程序显示 AI 解析（还要填了 Key、题库开了才显示；网页端不用）' AFTER mp_restore;
