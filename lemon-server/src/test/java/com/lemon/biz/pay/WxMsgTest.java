package com.lemon.biz.pay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.lemon.biz.pay.wx.WxMsg;
import com.lemon.biz.pay.wx.WxMsgCrypto;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WxMsgTest {

    private static final String AES_KEY = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG";

    @Test
    void sha1SignSortsParts() {
        // sha1("1700000000" + "nonce" + "token")（字典序）
        assertThat(WxMsgCrypto.sha1Sign("token", "1700000000", "nonce"))
                .isEqualTo(WxMsgCrypto.sha1Sign("nonce", "token", "1700000000"));
        assertThat(WxMsgCrypto.verify(WxMsgCrypto.sha1Sign("token", "1", "n"), "token", "1", "n")).isTrue();
        assertThat(WxMsgCrypto.verify("bad", "token", "1", "n")).isFalse();
        assertThat(WxMsgCrypto.verify(null, "token", "1", "n")).isFalse();
    }

    @Test
    void encryptDecryptRoundTrip() {
        String msg = "{\"Event\":\"xpay_goods_deliver_notify\",\"OutTradeNo\":\"LM2611301200001234\"}";
        String enc = WxMsgCrypto.encrypt(AES_KEY, "1234567890abcdef", msg, "wx1234567890abcdef");
        assertThat(WxMsgCrypto.decrypt(AES_KEY, enc, "wx1234567890abcdef")).isEqualTo(msg);
        // 不校验 AppID
        assertThat(WxMsgCrypto.decrypt(AES_KEY, enc, "")).isEqualTo(msg);
        assertThatThrownBy(() -> WxMsgCrypto.decrypt(AES_KEY, enc, "wxother")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void decryptLongMessageNeedingFullPadBlock() {
        // 长度恰好是 32 的倍数时要补满 32 字节
        String msg = "x".repeat(32 * 3 - 20 - 18);
        String enc = WxMsgCrypto.encrypt(AES_KEY, "1234567890abcdef", msg, "wx1234567890abcdef");
        assertThat(WxMsgCrypto.decrypt(AES_KEY, enc, "wx1234567890abcdef")).isEqualTo(msg);
    }

    @Test
    void parseXmlNested() {
        String xml = """
                <xml><ToUserName><![CDATA[gh_1]]></ToUserName><Event><![CDATA[xpay_goods_deliver_notify]]></Event>
                <OutTradeNo><![CDATA[LM1]]></OutTradeNo><Env>0</Env>
                <WeChatPayInfo><MchOrderNo><![CDATA[M1]]></MchOrderNo><PaidTime>1700000000</PaidTime></WeChatPayInfo>
                <GoodsInfo><ProductId><![CDATA[p1]]></ProductId><ActualPrice>1990</ActualPrice></GoodsInfo></xml>""";
        Map<String, Object> m = WxMsg.parse(xml);
        assertThat(m.get("Event")).isEqualTo("xpay_goods_deliver_notify");
        assertThat(WxMsg.integer(m.get("Env"))).isZero();
        assertThat(WxMsg.str(WxMsg.map(m.get("WeChatPayInfo")).get("MchOrderNo"))).isEqualTo("M1");
        assertThat(WxMsg.lng(WxMsg.map(m.get("WeChatPayInfo")).get("PaidTime"))).isEqualTo(1700000000L);
        assertThat(WxMsg.integer(WxMsg.map(m.get("GoodsInfo")).get("ActualPrice"))).isEqualTo(1990);
    }

    @Test
    void parseJson() {
        Map<String, Object> m = WxMsg.parse("{\"Event\":\"xpay_refund_notify\",\"RetCode\":0,\"RefundFee\":990}");
        assertThat(WxMsg.integer(m.get("RetCode"))).isZero();
        assertThat(WxMsg.integer(m.get("RefundFee"))).isEqualTo(990);
    }

    @Test
    void rejectsXxe() {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><xml><a>&e;</a></xml>";
        assertThatThrownBy(() -> WxMsg.parse(xml)).isInstanceOf(IllegalArgumentException.class);
    }
}
