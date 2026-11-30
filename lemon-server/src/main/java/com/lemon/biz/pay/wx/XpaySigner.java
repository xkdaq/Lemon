package com.lemon.biz.pay.wx;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 虚拟支付的两种签名（微信文档「签名详解」）：
 * <ul>
 *   <li>支付签名 paySig = hex(HMAC-SHA256(AppKey, uri + "&amp;" + body))：小程序调起支付时 uri 固定为 requestVirtualPayment，
 *       body 为 signData；服务端接口 uri 为接口路径（如 /xpay/query_order，不带查询串），body 为 POST 包体</li>
 *   <li>用户态签名 signature = hex(HMAC-SHA256(session_key, body))</li>
 * </ul>
 * 参与签名的 body 必须和实际发出去的逐字节一致，不能重新序列化。
 */
public final class XpaySigner {

    public static final String CLIENT_URI = "requestVirtualPayment";

    private XpaySigner() {
    }

    public static String paySig(String appKey, String uri, String body) {
        return hmac(appKey, uri + "&" + body);
    }

    public static String userSig(String sessionKey, String body) {
        return hmac(sessionKey, body);
    }

    private static String hmac(String key, String msg) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(msg.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("计算支付签名失败", e);
        }
    }
}
