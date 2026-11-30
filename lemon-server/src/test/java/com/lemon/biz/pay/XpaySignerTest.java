package com.lemon.biz.pay;

import static org.assertj.core.api.Assertions.assertThat;

import com.lemon.biz.pay.wx.XpaySigner;
import org.junit.jupiter.api.Test;

/** 微信文档「参考的 Python 脚本」里的测试向量 */
class XpaySignerTest {

    private static final String BODY = "{\"openid\": \"xxx\", \"user_ip\": \"127.0.0.1\", \"env\": 0}";

    @Test
    void paySigMatchesDocVector() {
        assertThat(XpaySigner.paySig("12345", "/xpay/query_user_balance", BODY))
                .isEqualTo("c37809f27c6d7fd1837ad2500a04512b66b34fd793a39a385fade56dca89a4b5");
    }

    @Test
    void userSigMatchesDocVector() {
        assertThat(XpaySigner.userSig("9hAb/NEYUlkaMBEsmFgzig==", BODY))
                .isEqualTo("089d9e8dc5d308977360c4b79ec600a93d736802802a807d634192328032f6c7");
    }
}
