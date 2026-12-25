-- 支付失败时微信返回的原始报错（wx.requestVirtualPayment 的 errMsg），close_reason 只有错误码，排查 iPhone 付不了时不够用
ALTER TABLE `pay_order`
  ADD COLUMN `fail_msg` VARCHAR(255) NULL COMMENT '支付失败时微信返回的原始报错' AFTER `close_reason`;
