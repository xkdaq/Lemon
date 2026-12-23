-- 模块「仅开通的用户可见」：开了以后，没开通（或已到期）的用户在首页、激活页、购买页都看不到这个模块，
-- 题库也打不开；后台给用户开通、或用户用激活码激活后才出现。用于给个别用户的定制题库
ALTER TABLE `module`
  ADD COLUMN `grant_only` TINYINT NOT NULL DEFAULT 0 COMMENT '1 仅开通的用户可见（收费模块才生效）' AFTER `pay_enabled`;
