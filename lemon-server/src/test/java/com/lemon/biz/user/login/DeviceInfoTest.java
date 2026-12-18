package com.lemon.biz.user.login;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DeviceInfoTest {

    @Test
    void iosWechatMiniProgram() {
        DeviceInfo d = DeviceInfo.parse("Mozilla/5.0 (iPhone; CPU iPhone OS 17_2_1 like Mac OS X) AppleWebKit/605.1.15 "
                + "(KHTML, like Gecko) Mobile/15E148 MicroMessenger/8.0.47(0x18002f2c) NetType/WIFI Language/zh_CN", null);
        assertThat(d).isEqualTo(new DeviceInfo("ios", "iOS 17.2.1", "iPhone", "微信 8.0.47"));
    }

    @Test
    void androidWechatMiniProgram() {
        DeviceInfo d = DeviceInfo.parse("Mozilla/5.0 (Linux; Android 14; 23113RKC6C Build/UKQ1.230804.001; wv) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/116.0.0.0 Mobile Safari/537.36 XWEB/1160065 "
                + "MMWEBSDK/20231202 MicroMessenger/8.0.47.2560(0x28002F30) WeChat/arm64 Weixin NetType/WIFI "
                + "Language/zh_CN ABI/arm64 MiniProgramEnv/android", null);
        assertThat(d).isEqualTo(new DeviceInfo("android", "Android 14", "23113RKC6C", "微信 8.0.47"));
    }

    @Test
    void devtools() {
        DeviceInfo d = DeviceInfo.parse("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/104.0.0.0 Safari/537.36 wechatdevtools/1.06.2405020 MicroMessenger/8.0.5 "
                + "Language/zh_CN webview/", null);
        assertThat(d.platform()).isEqualTo("devtools");
        assertThat(d.client()).isEqualTo("微信开发者工具");
    }

    @Test
    void desktopBrowsers() {
        assertThat(DeviceInfo.parse("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0.0.0 Safari/537.36", null))
                .isEqualTo(new DeviceInfo("windows", "Windows 10/11", "PC", "Chrome 120"));
        assertThat(DeviceInfo.parse("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0.0.0 Safari/537.36 Edg/120.0.2210.91", null).client()).isEqualTo("Edge 120");
        assertThat(DeviceInfo.parse("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
                + "(KHTML, like Gecko) Version/17.2 Safari/605.1.15", null))
                .isEqualTo(new DeviceInfo("mac", "macOS 10.15.7", "Mac", "Safari 17.2"));
    }

    @Test
    void chromeReducedUaHasNoModel() {
        DeviceInfo d = DeviceInfo.parse("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0.0.0 Mobile Safari/537.36", null);
        assertThat(d.device()).isNull();
        assertThat(d.os()).isEqualTo("Android 10");
    }

    @Test
    void clientHeaderWins() {
        DeviceInfo d = DeviceInfo.parse("Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) MicroMessenger/8.0.40",
                "p=ios;b=Apple;m=iPhone%2015%20Pro%3CiPhone16%2C1%3E;s=iOS%2017.2.1;w=8.0.47");
        assertThat(d).isEqualTo(new DeviceInfo("ios", "iOS 17.2.1", "iPhone 15 Pro", "微信 8.0.47"));
        assertThat(DeviceInfo.parse(null, "p=android;b=Xiaomi;m=23113RKC6C;s=Android%2014").device())
                .isEqualTo("Xiaomi 23113RKC6C");
        assertThat(DeviceInfo.parse(null, "b=HUAWEI;m=HUAWEI%20Mate%2060").device()).isEqualTo("HUAWEI Mate 60");
        // + 按字面保留；编码坏掉的字段丢掉，不影响其他字段
        assertThat(DeviceInfo.parse(null, "m=SM-G9910+;s=%E0%A4%A").device()).isEqualTo("SM-G9910+");
    }

    @Test
    void emptyInputs() {
        assertThat(DeviceInfo.parse(null, null)).isEqualTo(new DeviceInfo(null, null, null, null));
        assertThat(DeviceInfo.cut("x".repeat(80), 64)).hasSize(64);
    }
}
