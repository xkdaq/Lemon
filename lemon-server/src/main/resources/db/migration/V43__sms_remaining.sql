-- 短信剩余条数：管理员按 Spug 账户余量填写，每成功提交一条自动减 1；降到阈值、以及用完时推送飞书告警
INSERT INTO `sys_config` (`config_key`, `config_value`, `remark`) VALUES
  ('sms.remaining', '', '短信剩余条数：按 Spug 账户里的剩余量填（如 2000），之后每成功发一条自动减 1；充值后改成新的剩余量。留空表示不统计'),
  ('sms.alert_threshold', '100', '短信剩余告警阈值：剩余条数降到这个数时推送飞书告警，用完（0）时再推一次；填 0 表示只在用完时告警');
