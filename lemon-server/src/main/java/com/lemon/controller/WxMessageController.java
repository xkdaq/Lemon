package com.lemon.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.pay.service.PayOrderService;
import com.lemon.biz.pay.service.RefundService;
import com.lemon.biz.pay.wx.WxMsg;
import com.lemon.biz.pay.wx.WxMsgCrypto;
import com.lemon.biz.user.wx.WxMiniClient;
import io.swagger.v3.oas.annotations.Hidden;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 小程序「消息推送」入口（小程序后台 → 开发管理 → 消息推送，URL 填 https://接口域名/api/wx/message）。
 * <p>
 * GET：保存配置时微信校验 URL，验签通过原样返回 echostr。
 * POST：支持明文和安全模式（推荐安全模式 + JSON），验签后按 Event 分发：
 * xpay_goods_deliver_notify 发货、xpay_refund_notify 退款结果、xpay_subscribe_ios_refund_query_notify 苹果退款问询。
 * 处理成功回 ErrCode=0；处理出错回 ErrCode=1 让微信重推（最多 15 次）。不需要登录（不在 /api/app、/api/admin 下）。
 */
@Hidden
@Slf4j
@RestController
@RequestMapping("/api/wx")
@RequiredArgsConstructor
public class WxMessageController {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final SysConfigService configService;
    private final WxMiniClient wxMiniClient;
    private final PayOrderService orderService;
    private final RefundService refundService;

    @GetMapping(value = "/message", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> verify(@RequestParam(required = false) String signature,
                                         @RequestParam(required = false) String timestamp,
                                         @RequestParam(required = false) String nonce,
                                         @RequestParam(required = false) String echostr) {
        String token = token();
        if (token.isEmpty() || timestamp == null || nonce == null || !WxMsgCrypto.verify(signature, token, timestamp, nonce)) {
            log.warn("消息推送 URL 校验失败（Token 不一致或未配置）");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("invalid signature");
        }
        return ResponseEntity.ok(echostr == null ? "" : echostr);
    }

    @PostMapping("/message")
    public ResponseEntity<String> receive(@RequestParam(required = false) String signature,
                                          @RequestParam(required = false) String timestamp,
                                          @RequestParam(required = false) String nonce,
                                          @RequestParam(name = "msg_signature", required = false) String msgSignature,
                                          @RequestBody(required = false) String body) {
        String token = token();
        if (token.isEmpty() || timestamp == null || nonce == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("invalid signature");
        }
        boolean json = WxMsg.isJson(body);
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
                String aesKey = configService.getString(SysConfigService.WX_MSG_AES_KEY, "").trim();
                if (aesKey.isEmpty()) {
                    log.error("收到加密的消息推送，但后台没有配置 EncodingAESKey（系统参数 wx.msg_aes_key）");
                    return reply(json, 1, "aes key not configured");
                }
                String plain = WxMsgCrypto.decrypt(aesKey, encrypted, wxMiniClient.appid());
                json = WxMsg.isJson(plain);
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
                return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                        .body(JSON.writeValueAsString(refundService.iosRefundQuery(msg)));
            } else if (event != null && event.startsWith("xpay_")) {
                log.info("收到虚拟支付推送 {}：{}", event, msg);
            }
        } catch (Exception e) {
            log.error("处理消息推送失败 event={} msg={}", event, msg, e);
            return reply(json, 1, "internal error");
        }
        return reply(json, 0, "success");
    }

    private String token() {
        return configService.getString(SysConfigService.WX_MSG_TOKEN, "").trim();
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
