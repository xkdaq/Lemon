package com.lemon.biz.pay.wx;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.user.wx.WxMiniClient;
import com.lemon.common.BizException;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 微信小程序虚拟支付（道具直购）：生成调起支付的参数、查单、退款。
 * <p>
 * 每个小程序各自开通虚拟支付：OfferID / AppKey / 环境在后台「小程序管理」里按小程序配置，每个方法传入用哪个小程序。
 * access_token 复用 {@link WxMiniClient} 的缓存。
 * mock 模式（{@link WxMiniClient#mock(MiniApp)}：开发环境且没配 AppID / AppSecret）不调微信：下单返回假参数，查单返回 null，退款直接成功。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class XpayClient {

    private static final String API = "https://api.weixin.qq.com";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final WxMiniClient wxMiniClient;
    private final RestClient client = RestClient.create();

    /** 微信侧订单状态（query_order 的 order.status） */
    public static final int WX_PAID = 2;
    public static final int WX_PROVIDING = 3;
    public static final int WX_PROVIDED = 4;
    public static final int WX_REFUND_DEDUCTED = 5;
    public static final int WX_CLOSED = 6;
    public static final int WX_REFUND_FAILED = 7;
    public static final int WX_REFUND_RECEIVED = 8;

    public boolean mock(MiniApp app) {
        return wxMiniClient.mock(app);
    }

    /** 这个小程序当前的虚拟支付环境：0 现网 1 沙箱 */
    public int env(MiniApp app) {
        return app.getXpayEnv() != null && app.getXpayEnv() == 1 ? 1 : 0;
    }

    private static String offerId(MiniApp app) {
        return MiniApp.trim(app.getXpayOfferId());
    }

    private static String appKey(MiniApp app, int env) {
        return MiniApp.trim(env == 1 ? app.getXpaySandboxAppKey() : app.getXpayAppKey());
    }

    /** 这个小程序配好了 AppID、AppSecret、OfferID 和当前环境的 AppKey（mock 模式视为已配置） */
    public boolean configured(MiniApp app) {
        return mock(app) || (!offerId(app).isEmpty() && !appKey(app, env(app)).isEmpty()
                && !MiniApp.trim(app.getAppid()).isEmpty() && !MiniApp.trim(app.getSecret()).isEmpty());
    }

    /** wx.requestVirtualPayment 的参数（前端原样传入），mock = true 时前端不调微信，改调模拟支付接口 */
    public record PayParams(String mode, String signData, String paySig, String signature, boolean mock) {
    }

    /**
     * 生成调起支付的参数。signData 字段顺序固定，签名基于这个字符串本身，前端必须原样传入。
     */
    public PayParams payParams(MiniApp app, String productId, int price, String orderNo, String attach, String sessionKey, int env) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("offerId", mock(app) ? "mock-offer" : offerId(app));
        data.put("buyQuantity", 1);
        data.put("env", env);
        data.put("currencyType", "CNY");
        data.put("productId", productId);
        data.put("goodsPrice", price);
        data.put("outTradeNo", orderNo);
        data.put("attach", attach);
        String signData = json(data);
        if (mock(app)) {
            return new PayParams("short_series_goods", signData, "mock", "mock", true);
        }
        BizException.throwIf(sessionKey == null || sessionKey.isEmpty(), "微信登录状态已过期，请重试");
        return new PayParams("short_series_goods", signData,
                XpaySigner.paySig(appKey(app, env), XpaySigner.CLIENT_URI, signData),
                XpaySigner.userSig(sessionKey, signData), false);
    }

    /** query_order 返回的订单（只取用得到的字段） */
    public record WxOrder(String orderId, int status, int orderType, int orderFee, int paidFee, int refundFee,
                          int leftFee, long paidTime, String wxOrderId, String channelOrderId, String wxpayOrderId) {

        public boolean paid() {
            return status == WX_PAID || status == WX_PROVIDING || status == WX_PROVIDED;
        }

        public boolean refundDone() {
            return status == WX_REFUND_DEDUCTED || status == WX_REFUND_RECEIVED;
        }

        /** 7 苹果 iOS 支付 */
        public boolean apple() {
            return orderType == 7 || orderType == 8;
        }
    }

    /**
     * 查单：orderId 可以是支付单号（outTradeNo）也可以是退款单号（refund_order_id）。
     * mock 模式返回 null；微信返回错误时抛 BizException。
     */
    public WxOrder queryOrder(MiniApp app, String openid, int env, String orderId) {
        if (mock(app)) {
            return null;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("openid", openid);
        body.put("env", env);
        body.put("order_id", orderId);
        Map<?, ?> resp = post(app, "/xpay/query_order", body, env);
        if (!(resp.get("order") instanceof Map<?, ?> o)) {
            throw new BizException("微信查单没有返回订单");
        }
        return new WxOrder(str(o.get("order_id")), num(o.get("status")), num(o.get("order_type")),
                num(o.get("order_fee")), num(o.get("paid_fee")), num(o.get("refund_fee")), num(o.get("left_fee")),
                num(o.get("paid_time")), str(o.get("wx_order_id")), str(o.get("channel_order_id")),
                str(o.get("wxpay_order_id")));
    }

    /** refund_order 的结果 */
    public record RefundResult(String refundWxOrderId) {
    }

    /**
     * 启动退款任务（只表示任务启动成功，结果看 xpay_refund_notify 或用退款单号 query_order）。
     *
     * @param leftFee 当前单剩余可退金额（分）
     * @param userInitiated true = 用户自己发起（req_from=2），false = 人工客服退款（req_from=1）
     */
    public RefundResult refundOrder(MiniApp app, String openid, int env, String orderNo, String refundNo, int leftFee,
                                    int refundFee, boolean userInitiated) {
        if (mock(app)) {
            return new RefundResult("mock-" + refundNo);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("openid", openid);
        body.put("order_id", orderNo);
        body.put("refund_order_id", refundNo);
        body.put("left_fee", leftFee);
        body.put("refund_fee", refundFee);
        body.put("biz_meta", "");
        // 3 意愿问题，用户主动退款 / 5 其他原因
        body.put("refund_reason", userInitiated ? "3" : "5");
        body.put("req_from", userInitiated ? "2" : "1");
        body.put("env", env);
        Map<?, ?> resp = post(app, "/xpay/refund_order", body, env);
        return new RefundResult(str(resp.get("refund_wx_order_id")));
    }

    private Map<?, ?> post(MiniApp app, String uri, Map<String, Object> body, int env) {
        String key = appKey(app, env);
        BizException.throwIf(key.isEmpty(), "虚拟支付还没有配置 AppKey");
        String payload = json(body);
        String sig = XpaySigner.paySig(key, uri, payload);
        Map<?, ?> resp = call(uri, payload, sig, wxMiniClient.accessToken(app, false));
        int err = num(resp.get("errcode"));
        if (err == 40001 || err == 42001) {
            resp = call(uri, payload, sig, wxMiniClient.accessToken(app, true));
            err = num(resp.get("errcode"));
        }
        if (err != 0) {
            log.warn("虚拟支付接口 {} 失败 body={} resp={}", uri, payload, resp);
            throw new BizException("微信返回：" + resp.get("errmsg") + "（" + err + "）");
        }
        return resp;
    }

    private Map<?, ?> call(String uri, String payload, String sig, String token) {
        String text;
        try {
            // 带 Content-Length 发送（分块传输会被微信拒绝，见 WxMiniClient.postJson）；token、签名都是字母数字，不用编码
            text = WxMiniClient.postJson(client, API + uri + "?access_token=" + token + "&pay_sig=" + sig, payload);
        } catch (Exception e) {
            log.warn("调用虚拟支付接口 {} 失败", uri, e);
            throw new BizException("连不上微信服务器，请稍后再试");
        }
        try {
            Map<?, ?> m = text == null ? null : JSON.readValue(text, Map.class);
            if (m == null) {
                throw new BizException("微信没有返回数据");
            }
            return m;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("虚拟支付接口 {} 返回的不是 JSON: {}", uri, text);
            throw new BizException("微信返回的数据无法解析");
        }
    }

    private static String json(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static int num(Object o) {
        if (o instanceof Number n) {
            return n.intValue();
        }
        try {
            return o == null ? 0 : Integer.parseInt(String.valueOf(o));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String str(Object o) {
        return o == null || String.valueOf(o).isEmpty() ? null : String.valueOf(o);
    }
}
