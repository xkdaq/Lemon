-- 虚拟商品购买后不支持退款：用户不能在小程序里申请退款（app.refund_days 改为 0），确需退款联系客服、由后台在订单详情里退款。
-- 管理员已经改过的值 / 文档不动。
UPDATE `sys_config`
   SET `config_value` = '0',
       `remark` = '支付后多少天内用户可以在小程序申请退款（默认 0 = 不开放，虚拟商品不支持退款，客服可在后台订单详情里退款）'
 WHERE `config_key` = 'app.refund_days' AND `config_value` = '7';

UPDATE `sys_config`
   SET `remark` = '支付后多少天内用户可以在小程序申请退款（默认 0 = 不开放，虚拟商品不支持退款，客服可在后台订单详情里退款）'
 WHERE `config_key` = 'app.refund_days';

UPDATE `app_document`
   SET `content` = '1. 购买的是题库模块的使用权限，属于虚拟商品，支付成功后立即开通，在有效期内可以使用该模块下的全部题库和功能。
2. 有效期按所购套餐计算：「N 天」套餐从购买时起算，模块未到期时续费会在原到期时间上顺延；「到某日」套餐在该日 23:59:59 到期。
3. 虚拟商品一经购买开通，不支持退款。请在购买前先免费试做每个章节的前几题，确认适合再购买。
4. 如遇重复购买、支付后未开通、无法使用等问题，请在「设置 → 联系客服」联系我们处理。
5. 使用 iPhone 购买的订单由 Apple 收款，相关问题以 Apple 的规定为准。'
 WHERE `doc_key` = 'purchase' AND `content` LIKE '%支付后 7 天内可以在「我的 → 我的订单」申请退款%';
