-- 数据统计「成本」用：短信费用 = 已提交的短信条数 × 单价。留空表示没填，统计页只显示条数
INSERT INTO `sys_config` (`config_key`, `config_value`, `remark`) VALUES
  ('sms.price', '', '短信单价，元 / 条（按 Spug 实际扣费填，如 0.05）；数据统计里用「已提交的条数 × 单价」估算短信费用，留空只显示条数');
