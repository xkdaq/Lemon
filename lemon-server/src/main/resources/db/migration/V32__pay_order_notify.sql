-- 付款通知：订单支付成功时推送到飞书群（需要先配置 notify.feishu_webhook）
INSERT INTO `sys_config` (`config_key`, `config_value`, `remark`) VALUES
  ('notify.pay_order', '1', '付款成功时推送到飞书群（1 推送 / 0 不推送；带用户、套餐、实付、分销分成和今日累计）');
