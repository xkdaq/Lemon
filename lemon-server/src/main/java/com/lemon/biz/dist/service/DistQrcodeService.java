package com.lemon.biz.dist.service;

import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.user.wx.WxMiniClient;
import java.time.Duration;
import java.util.Base64;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 分销用户的专属小程序码：扫码打开首页，scene = i=邀请码（小程序启动时读出来记下，注册时带上）。
 * 码是当前小程序的（有多个小程序时，在哪个小程序里打开就生成哪个的）。
 * 同一个小程序 + 邀请码 + 版本生成一次后在 Redis 缓存 30 天（微信接口有调用频率限制）。
 */
@Service
@RequiredArgsConstructor
public class DistQrcodeService {

    public static final String PAGE = "pages/index/index";
    private static final Set<String> ENVS = Set.of("release", "trial", "develop");
    private static final Duration TTL = Duration.ofDays(30);

    private final WxMiniClient wxMiniClient;
    private final MiniAppService miniApps;
    private final StringRedisTemplate redis;

    /**
     * @param envVersion 小程序码打开的版本：release 正式版（默认）/ trial 体验版 / develop 开发版
     */
    public byte[] qrcode(String inviteCode, String envVersion) {
        String env = envVersion != null && ENVS.contains(envVersion) ? envVersion : "release";
        MiniApp app = miniApps.wxApp();
        String key = "dist:qr:" + MiniApp.trim(app.getAppid()) + ":" + env + ":" + inviteCode;
        String cached = redis.opsForValue().get(key);
        if (cached != null) {
            return Base64.getDecoder().decode(cached);
        }
        byte[] img = wxMiniClient.wxacode(app, "i=" + inviteCode, PAGE, env);
        redis.opsForValue().set(key, Base64.getEncoder().encodeToString(img), TTL);
        return img;
    }
}
