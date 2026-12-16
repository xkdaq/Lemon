-- 按小程序（端）配置：显示名称、首页标语、分享标题、主题、客服、小程序功能开关；
-- 公告 / 轮播图显示在哪些端；背诵资料所属模块（跟随各端的模块显示设置）

ALTER TABLE mini_app
    ADD COLUMN brand_name     VARCHAR(32)  NULL COMMENT '用户端显示的名称（首页、海报、协议里的 {{名称}}）；空 = 默认品牌名' AFTER name,
    ADD COLUMN slogan         VARCHAR(20)  NULL COMMENT '首页标语；空 = 系统参数 app.home_slogan' AFTER brand_name,
    ADD COLUMN share_title    VARCHAR(30)  NULL COMMENT '分享标题；空 = 系统参数 app.share_title' AFTER slogan,
    ADD COLUMN theme          VARCHAR(16)  NULL COMMENT '主题配色；空 = 系统参数 app.theme' AFTER share_title,
    ADD COLUMN service_wechat VARCHAR(40)  NULL COMMENT '客服微信号；空 = 系统参数 app.service_wechat' AFTER theme,
    ADD COLUMN service_note   VARCHAR(100) NULL COMMENT '客服说明；空 = 系统参数 app.service_note' AFTER service_wechat,
    ADD COLUMN mp_pay         TINYINT      NOT NULL DEFAULT 0 COMMENT '小程序显示购买入口（网页端不用）' AFTER all_modules,
    ADD COLUMN mp_activation  TINYINT      NOT NULL DEFAULT 0 COMMENT '小程序显示激活码入口（网页端始终显示）' AFTER mp_pay,
    ADD COLUMN mp_restore     TINYINT      NOT NULL DEFAULT 0 COMMENT '小程序显示恢复老系统错题入口（网页端始终显示）' AFTER mp_activation;

-- 已经有小程序记录的（V34 后启动过），开关沿用原系统参数；第一次启动时 MiniAppBootstrap 建记录也会沿用
UPDATE mini_app
SET mp_pay        = IFNULL((SELECT config_value = '1' FROM sys_config WHERE config_key = 'app.mp_pay'), 0),
    mp_activation = IFNULL((SELECT config_value = '1' FROM sys_config WHERE config_key = 'app.mp_activation'), 0),
    mp_restore    = IFNULL((SELECT config_value = '1' FROM sys_config WHERE config_key = 'app.mp_restore'), 0)
WHERE type = 1;

UPDATE sys_config
SET remark = CONCAT(remark, '；「小程序管理」里可按小程序单独设置，没设置的用这里的')
WHERE config_key IN ('app.home_slogan', 'app.share_title', 'app.theme', 'app.service_wechat', 'app.service_note');

ALTER TABLE notice
    ADD COLUMN app_ids VARCHAR(255) NULL COMMENT '显示在哪些端（mini_app.id，逗号分隔）；空 = 全部' AFTER status;
ALTER TABLE banner
    ADD COLUMN app_ids VARCHAR(255) NULL COMMENT '显示在哪些端（mini_app.id，逗号分隔）；空 = 全部' AFTER status;

ALTER TABLE recite_book
    ADD COLUMN module_id BIGINT NULL COMMENT '所属模块：只在显示这个模块的端里出现；空 = 所有端' AFTER name;
-- 导入时对照过题库的，默认归到题库所在模块
UPDATE recite_book r JOIN question_bank b ON b.id = r.link_bank_id
SET r.module_id = b.module_id
WHERE r.module_id IS NULL;
