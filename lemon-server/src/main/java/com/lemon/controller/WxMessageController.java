package com.lemon.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.pay.service.PayOrderService;
import com.lemon.biz.pay.service.RefundService;
import com.lemon.biz.pay.wx.WxMsg;
import com.lemon.biz.pay.wx.WxMsgCrypto;
import io.swagger.v3.oas.annotations.Hidden;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 小程序「消息推送」入口（小程序后台 → 开发管理 → 消息推送，URL 填 https://接口域名/api/wx/message/{AppID}）。
 * 每个小程序用自己的 Token / EncodingAESKey（后台「小程序管理」里配置）；
 * 不带 AppID 的老地址 /api/wx/message 按默认小程序（最早添加的那个）处理，已经配好的不用改。
 * <p>
 * GET：保存配置时微信校验 URL，验签通过原样返回 echostr。
 * POST：支持明文和安全模式（推荐安全模式 + JSON），验签后按 Event 分发：
 * xpay_goods_deliver_notify 发货、xpay_refund_notify 退款结果、xpay_subscribe_ios_refund_query_notify 苹果退款问询。
 * 回包：处理成功时，安全模式回纯文本 success（微信规定安全模式下只有空串和 success 可以不加密），明文模式回 ErrCode=0；
 * 处理出错时回 ErrCode=1 让微信重推（最多 15 次）。苹果退款问询的应答在安全模式下加密后回给微信。
 * 不需要登录（不在 /api/app、/api/admin 下）。
 */
@Hidden
@Slf4j
@RestController
@RequestMapping("/api/wx")
@RequiredArgsConstructor
public class WxMessageController {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final MiniAppService miniApps;
    private final PayOrderService orderService;
    private final RefundService refundService;

    @GetMapping(value = {"/message", "/message/{appid}"}, produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> verify(@PathVariable(required = false) String appid,
                                         @RequestParam(required = false) String signature,
                                         @RequestParam(required = false) String timestamp,
                                         @RequestParam(required = false) String nonce,
                                         @RequestParam(required = false) String echostr) {
        String token = MiniApp.trim(miniApps.byAppid(appid).getMsgToken());
        if (token.isEmpty() || timestamp == null || nonce == null || !WxMsgCrypto.verify(signature, token, timestamp, nonce)) {
            log.warn("消息推送 URL 校验失败（Token 不一致或未配置）appid={}", appid);
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("invalid signature");
        }
        return ResponseEntity.ok(echostr == null ? "" : echostr);
    }

    @PostMapping({"/message", "/message/{appid}"})
    public ResponseEntity<String> receive(@PathVariable(required = false) String appid,
                                          @RequestParam(required = false) String signature,
                                          @RequestParam(required = false) String timestamp,
                                          @RequestParam(required = false) String nonce,
                                          @RequestParam(name = "msg_signature", required = false) String msgSignature,
                                          @RequestBody(required = false) String body) {
        MiniApp app = miniApps.byAppid(appid);
        String token = MiniApp.trim(app.getMsgToken());
        if (token.isEmpty() || timestamp == null || nonce == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("invalid signature");
        }
        boolean json = WxMsg.isJson(body);
        // 安全模式（推送是密文）：成功回包只能是 success，其他回包要加密
        boolean secure = false;
        String aesKey = null;
        Map<String, Object> msg;
        try {
            Map<String, Object> outer = WxMsg.parse(body);
            String encrypted = WxMsg.str(outer.get("Encrypt"));
            if (encrypted != null) {
                // 安全模式：验 msg_signature 后解密
                if (!WxMsgCrypto.verify(msgSignature, token, timestamp, nonce, encrypted)) {
                    log.warn("消息推送 msg_signature 校验失败");
                    return ResponseEntity.status(HttpStatus.FORBIDDEN).body("invalid signature");
                }
                aesKey = MiniApp.trim(app.getMsgAesKey());
                if (aesKey.isEmpty()) {
                    log.error("收到加密的消息推送，但小程序 {} 没有配置 EncodingAESKey（后台「小程序管理」）", app.getAppid());
                    return reply(json, 1, "aes key not configured");
                }
                String plain = WxMsgCrypto.decrypt(aesKey, encrypted, MiniApp.trim(app.getAppid()));
                secure = true;
                msg = WxMsg.parse(plain);
            } else {
                if (!WxMsgCrypto.verify(signature, token, timestamp, nonce)) {
                    log.warn("消息推送 signature 校验失败");
                    return ResponseEntity.status(HttpStatus.FORBIDDEN).body("invalid signature");
                }
                msg = outer;
            }
        } catch (IllegalArgumentException e) {
            log.warn("消息推送无法解析：{}", e.getMessage());
            return reply(json, 1, "bad message");
        }

        String event = WxMsg.str(msg.get("Event"));
        try {
            if ("xpay_goods_deliver_notify".equals(event)) {
                log.info("收到发货推送 {}", msg);
                orderService.onDeliverNotify(msg);
            } else if ("xpay_refund_notify".equals(event)) {
                log.info("收到退款推送 {}", msg);
                refundService.onRefundNotify(msg);
            } else if ("xpay_subscribe_ios_refund_query_notify".equals(event)) {
                Map<String, Object> answer = refundService.iosRefundQuery(msg);
                return secure ? encryptedReply(json, answer, token, aesKey, MiniApp.trim(app.getAppid())) : plainReply(json, answer);
            } else if (event != null && event.startsWith("xpay_")) {
                log.info("收到虚拟支付推送 {}：{}", event, msg);
            }
        } catch (Exception e) {
            log.error("处理消息推送失败 event={} msg={}", event, msg, e);
            return reply(json, 1, "internal error");
        }
        return secure ? ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body("success") : reply(json, 0, "success");
    }

    /** 明文模式的业务应答：按配置的数据格式回 JSON 或 XML */
    private static ResponseEntity<String> plainReply(boolean json, Map<String, Object> answer) throws Exception {
        return json
                ? ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(JSON.writeValueAsString(answer))
                : ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(toXml(answer));
    }

    /** 安全模式的业务应答：明文加密后回 Encrypt + MsgSignature + TimeStamp + Nonce */
    private static ResponseEntity<String> encryptedReply(boolean json, Map<String, Object> answer, String token, String aesKey,
                                                         String appid) throws Exception {
        String plain = json ? JSON.writeValueAsString(answer) : toXml(answer);
        String encrypt = WxMsgCrypto.encrypt(aesKey, randomStr(16), plain, appid);
        String ts = String.valueOf(System.currentTimeMillis() / 1000);
        String nonce = randomStr(10);
        String sig = WxMsgCrypto.sha1Sign(token, ts, nonce, encrypt);
        if (json) {
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("Encrypt", encrypt);
            body.put("MsgSignature", sig);
            body.put("TimeStamp", Long.parseLong(ts));
            body.put("Nonce", nonce);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(JSON.writeValueAsString(body));
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body("<xml><Encrypt><![CDATA[" + encrypt
                + "]]></Encrypt><MsgSignature><![CDATA[" + sig + "]]></MsgSignature><TimeStamp>" + ts
                + "</TimeStamp><Nonce><![CDATA[" + nonce + "]]></Nonce></xml>");
    }

    private static String toXml(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder("<xml>");
        m.forEach((k, v) -> sb.append('<').append(k).append('>')
                .append(v instanceof Number ? v : "<![CDATA[" + v + "]]>").append("</").append(k).append('>'));
        return sb.append("</xml>").toString();
    }

    private static final String RANDOM_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private static String randomStr(int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(RANDOM_CHARS.charAt(RANDOM.nextInt(RANDOM_CHARS.length())));
        }
        return sb.toString();
    }

    private static ResponseEntity<String> reply(boolean json, int code, String msg) {
        if (json) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body("{\"ErrCode\":" + code + ",\"ErrMsg\":\"" + msg + "\"}");
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML)
                .body("<xml><ErrCode>" + code + "</ErrCode><ErrMsg><![CDATA[" + msg + "]]></ErrMsg></xml>");
    }
}
