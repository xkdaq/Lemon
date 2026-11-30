package com.lemon.biz.user.wx;

import com.lemon.biz.operation.service.SysConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lemon.common.BizException;
import java.time.Duration;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 微信小程序服务端接口：登录凭证校验（code 换 openid）、手机号快速验证（phoneCode 换手机号）。
 * <p>
 * access_token 用「稳定版」接口获取（多实例 / 重启不会互相顶掉），缓存在 Redis，提前 5 分钟过期。
 * mock 模式（开发环境默认开）不调微信：所有 code 都当成同一个微信（openid = mock-devtools），
 * code 写成 "mock:xxx" 时 openid = mock-xxx（模拟不同微信）；phoneCode 原样当手机号。方便本地和自动化测试。
 * <p>
 * AppID / AppSecret 优先用后台「系统参数」里填的（每次调用时读取，改了立即生效），留空时用环境变量 WX_APPID / WX_SECRET。
 */
@Slf4j
@Component
public class WxMiniClient {

    private static final String API = "https://api.weixin.qq.com";
    /** access_token 按 AppID 分开缓存：后台换了小程序不会用到旧的 token */
    private static final String TOKEN_KEY = "wx:mini:access_token:";

    private final String envAppid;
    private final String envSecret;
    private final boolean mockEnabled;
    private final StringRedisTemplate redis;
    private final SysConfigService configService;
    private final RestClient client = RestClient.create();
    private static final ObjectMapper JSON = new ObjectMapper();

    public WxMiniClient(@Value("${lemon.wx.appid:}") String appid,
                        @Value("${lemon.wx.secret:}") String secret,
                        @Value("${lemon.wx.mock:false}") boolean mock,
                        StringRedisTemplate redis,
                        SysConfigService configService) {
        this.envAppid = appid == null ? "" : appid.trim();
        this.envSecret = secret == null ? "" : secret.trim();
        this.mockEnabled = mock;
        this.redis = redis;
        this.configService = configService;
    }

    public String appid() {
        return configService.getString(SysConfigService.WX_APPID, envAppid).trim();
    }

    private String secret() {
        return configService.getString(SysConfigService.WX_SECRET, envSecret).trim();
    }

    /** mock 只在开了 mock 且后台、环境变量都没配 AppID 时生效（虚拟支付也跟着 mock） */
    public boolean mock() {
        return mockEnabled && appid().isEmpty();
    }

    /**
     * 后台保存 AppSecret 前校验：用一个假的 code 调 jscode2session，
     * AppID / AppSecret 对的话微信只会报 code 无效（40029），不对会报 40013 / 40125 等。
     * 不需要 IP 白名单，也不会刷新 access_token。
     */
    public void verify(String secret) {
        String appid = appid();
        BizException.throwIf(appid.isEmpty(), "请先填写并保存小程序 AppID");
        Map<?, ?> resp;
        try {
            resp = parse(client.get()
                    .uri(API + "/sns/jscode2session?appid={a}&secret={s}&js_code={c}&grant_type=authorization_code",
                            appid, secret, "lemon-verify")
                    .retrieve().body(String.class));
        } catch (Exception e) {
            log.warn("校验小程序 AppSecret 时连不上微信", e);
            throw new BizException("连不上微信服务器，暂时无法校验，请稍后再试");
        }
        String err = resp == null ? "" : String.valueOf(resp.get("errcode"));
        if ("40013".equals(err)) {
            throw new BizException("AppID 不对，请检查后重新保存 AppID");
        }
        if ("40125".equals(err) || "40001".equals(err)) {
            throw new BizException("AppSecret 不对，请到小程序后台确认（重置过的话旧的会失效）");
        }
        if (!"40029".equals(err) && !"40163".equals(err)) {
            log.warn("校验小程序 AppSecret 返回 {}", resp);
            throw new BizException("微信返回：" + (resp == null ? "无响应" : resp.get("errmsg")));
        }
    }

    /** code2session 结果；unionid 只有小程序绑定了开放平台才有；sessionKey 用于虚拟支付的用户态签名，不落库 */
    public record Session(String openid, String unionid, String sessionKey) {
    }

    /** wx.login 拿到的 code 换 openid（code 只能用一次，5 分钟有效） */
    public Session code2Session(String code) {
        if (mock()) {
            // 开发者工具每次 wx.login 的 code 都不同，而真实 openid 对同一个微信是固定的：
            // 默认当成同一个微信用户；接口测试要模拟不同微信时传 code = "mock:<任意标识>"
            return new Session(code.startsWith("mock:") ? "mock-" + code.substring(5) : "mock-devtools", null, "mock-session-key");
        }
        checkConfigured();
        Map<?, ?> resp = parse(client.get()
                .uri(API + "/sns/jscode2session?appid={a}&secret={s}&js_code={c}&grant_type=authorization_code",
                        appid(), secret(), code)
                .retrieve().body(String.class));
        Object openid = resp == null ? null : resp.get("openid");
        if (openid == null) {
            log.warn("jscode2session 失败 resp={}", resp);
            throw new BizException("微信登录失败，请重试");
        }
        Object unionid = resp.get("unionid");
        Object sessionKey = resp.get("session_key");
        return new Session(String.valueOf(openid), unionid == null ? null : String.valueOf(unionid),
                sessionKey == null ? null : String.valueOf(sessionKey));
    }

    /** 手机号快速验证：button open-type=getPhoneNumber 拿到的 code 换手机号（不带区号） */
    public String phoneNumber(String phoneCode) {
        if (mock()) {
            return phoneCode;
        }
        checkConfigured();
        Map<?, ?> resp = callPhone(phoneCode, accessToken(false));
        Object err = resp == null ? null : resp.get("errcode");
        // access_token 失效（被别处刷新等）：强制刷新后重试一次
        if (err != null && ("40001".equals(String.valueOf(err)) || "42001".equals(String.valueOf(err)))) {
            resp = callPhone(phoneCode, accessToken(true));
        }
        Object info = resp == null ? null : resp.get("phone_info");
        if (!(info instanceof Map<?, ?> m) || m.get("purePhoneNumber") == null) {
            log.warn("getuserphonenumber 失败 resp={}", resp);
            throw new BizException("获取手机号失败，请重试");
        }
        return String.valueOf(m.get("purePhoneNumber"));
    }

    private Map<?, ?> callPhone(String phoneCode, String token) {
        return parse(postJson(client, API + "/wxa/business/getuserphonenumber?access_token=" + token, Map.of("code", phoneCode)));
    }

    /**
     * POST JSON 到微信接口，返回响应原文。请求体先序列化成字节再发，保证带 Content-Length：
     * 直接把 Map 交给 RestClient 时 Jackson 边写边发，会走分块传输（Transfer-Encoding: chunked），
     * 微信接口对分块请求返回 HTTP 412（2026-11-30 线上获取 access_token 因此失败）。
     */
    public static String postJson(RestClient client, String url, Object body) {
        byte[] bytes;
        try {
            bytes = body instanceof String str ? str.getBytes(java.nio.charset.StandardCharsets.UTF_8) : JSON.writeValueAsBytes(body);
        } catch (Exception e) {
            throw new IllegalStateException("序列化请求失败", e);
        }
        return client.post().uri(java.net.URI.create(url))
                .contentType(MediaType.APPLICATION_JSON).contentLength(bytes.length).body(bytes)
                .retrieve().body(String.class);
    }

    /**
     * 不限数量的小程序码（getwxacodeunlimit），返回图片字节。scene 最多 32 个字符；envVersion：release / trial / develop。
     * mock 模式返回一张占位图。
     */
    public byte[] wxacode(String scene, String page, String envVersion) {
        if (mock()) {
            return placeholderCode();
        }
        checkConfigured();
        Map<String, Object> body = Map.of("scene", scene, "page", page, "check_path", false,
                "env_version", envVersion, "width", 430);
        for (int attempt = 0; attempt < 2; attempt++) {
            org.springframework.http.ResponseEntity<byte[]> resp;
            try {
                byte[] payload = JSON.writeValueAsBytes(body);
                resp = client.post().uri(java.net.URI.create(API + "/wxa/getwxacodeunlimit?access_token=" + accessToken(attempt > 0)))
                        .contentType(MediaType.APPLICATION_JSON).contentLength(payload.length).body(payload)
                        .retrieve().toEntity(byte[].class);
            } catch (BizException e) {
                throw e;
            } catch (Exception e) {
                log.warn("生成小程序码失败", e);
                throw new BizException("生成小程序码失败，请稍后再试");
            }
            byte[] bytes = resp.getBody() == null ? new byte[0] : resp.getBody();
            MediaType type = resp.getHeaders().getContentType();
            if (type != null && type.getType().equals("image")) {
                return bytes;
            }
            Map<?, ?> err = parse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            String code = err == null ? "" : String.valueOf(err.get("errcode"));
            if (attempt == 0 && ("40001".equals(code) || "42001".equals(code))) {
                continue;
            }
            log.warn("生成小程序码失败 resp={}", err);
            throw new BizException("生成小程序码失败：" + (err == null ? "微信无响应" : err.get("errmsg")));
        }
        throw new BizException("生成小程序码失败，请稍后再试");
    }

    /** mock 模式的占位「小程序码」：灰色圆底 + 中心方块，只用于本地联调 */
    private static byte[] placeholderCode() {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(430, 430, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, 430, 430);
        g.setColor(new java.awt.Color(60, 60, 60));
        g.fillOval(15, 15, 400, 400);
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(165, 165, 100, 100);
        g.dispose();
        try (java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            javax.imageio.ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 稳定版 access_token（Redis 缓存）；forceRefresh 在微信返回 token 失效时用 */
    public String accessToken(boolean forceRefresh) {
        String appid = appid();
        String tokenKey = TOKEN_KEY + appid;
        if (!forceRefresh) {
            String cached = redis.opsForValue().get(tokenKey);
            if (cached != null) {
                return cached;
            }
        }
        Map<?, ?> resp;
        try {
            resp = parse(postJson(client, API + "/cgi-bin/stable_token", Map.of("grant_type", "client_credential",
                    "appid", appid, "secret", secret(), "force_refresh", forceRefresh)));
        } catch (org.springframework.web.client.RestClientException e) {
            log.error("获取小程序 access_token 请求失败：{}", e.getMessage());
            throw new BizException("微信服务暂时不可用，请稍后再试");
        }
        Object token = resp == null ? null : resp.get("access_token");
        if (token == null) {
            log.error("获取小程序 access_token 失败 resp={}", resp);
            throw new BizException("微信服务暂时不可用，请稍后再试");
        }
        long expires = resp.get("expires_in") instanceof Number n ? n.longValue() : 7200;
        redis.opsForValue().set(tokenKey, String.valueOf(token), Duration.ofSeconds(Math.max(60, expires - 300)));
        return String.valueOf(token);
    }

    /** 微信接口返回的是 JSON，但 jscode2session 的 Content-Type 是 text/plain，所以按字符串取回再自己解析 */
    private static Map<?, ?> parse(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return JSON.readValue(body, Map.class);
        } catch (Exception e) {
            log.warn("微信接口返回的不是 JSON: {}", body.length() > 200 ? body.substring(0, 200) : body);
            return null;
        }
    }

    private void checkConfigured() {
        BizException.throwIf(appid().isEmpty() || secret().isEmpty(), "小程序登录暂未开通");
    }
}
