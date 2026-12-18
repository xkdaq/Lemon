package com.lemon.biz.user.login;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 登录设备：优先用客户端上报的 X-Device 头（新版本小程序 / 网页端带，形如 p=ios;b=Apple;m=iPhone%2015;s=iOS%2017.2;w=8.0.47，
 * 每个值都做过 encodeURIComponent），没有的字段再从 User-Agent 里解析。
 *
 * @param platform ios / android / harmony / windows / mac / linux / devtools
 * @param os       系统和版本，如 iOS 17.2、Android 14
 * @param device   机型，如 iPhone 15 Pro、Xiaomi 23113RKC6C；iPhone 的 User-Agent 里没有具体型号，只有「iPhone」
 * @param client   微信版本或浏览器，如 微信 8.0.47、Chrome 120
 */
public record DeviceInfo(String platform, String os, String device, String client) {

    private static final Pattern IOS = Pattern.compile("(?:iPhone|CPU) OS (\\d+(?:_\\d+)*)");
    private static final Pattern ANDROID = Pattern.compile("Android (\\d+(?:\\.\\d+)*)");
    private static final Pattern ANDROID_MODEL = Pattern.compile("Android [^;)]*;\\s*([^;)]+?)(?:\\s+Build/[^;)]*)?\\s*[;)]");
    private static final Pattern HARMONY = Pattern.compile("(?:OpenHarmony|HarmonyOS)[ /]?(\\d+(?:\\.\\d+)*)?");
    private static final Pattern MAC = Pattern.compile("Mac OS X (\\d+(?:[_.]\\d+)*)");
    private static final Pattern WIN = Pattern.compile("Windows NT (\\d+\\.\\d+)");
    private static final Pattern WECHAT = Pattern.compile("MicroMessenger/(\\d+\\.\\d+\\.\\d+)");
    private static final Pattern EDGE = Pattern.compile("Edg(?:A|iOS)?/(\\d+)");
    private static final Pattern FIREFOX = Pattern.compile("(?:Firefox|FxiOS)/(\\d+)");
    private static final Pattern CHROME = Pattern.compile("(?:Chrome|CriOS)/(\\d+)");
    private static final Pattern SAFARI = Pattern.compile("Version/(\\d+(?:\\.\\d+)?).*Safari/");

    public static DeviceInfo parse(String userAgent, String deviceHeader) {
        String ua = userAgent == null ? "" : userAgent;
        Map<String, String> h = header(deviceHeader);

        String platform = h.get("p");
        if (platform == null || platform.isBlank()) {
            platform = platformOf(ua);
        }
        String os = h.getOrDefault("s", "");
        if (os.isBlank()) {
            os = osOf(ua);
        }
        String device = deviceOf(h.get("b"), h.get("m"));
        if (device == null) {
            device = deviceOf(ua);
        }
        String client = h.containsKey("w") && !h.get("w").isBlank() ? "微信 " + h.get("w") : clientOf(ua);
        if ("devtools".equals(platform)) {
            client = "微信开发者工具";
        }
        return new DeviceInfo(cut(lower(platform), 16), cut(os, 64), cut(device, 64), cut(client, 64));
    }

    static Map<String, String> header(String value) {
        Map<String, String> m = new HashMap<>();
        if (value == null || value.isBlank()) {
            return m;
        }
        for (String part : value.split(";")) {
            int i = part.indexOf('=');
            if (i <= 0) {
                continue;
            }
            try {
                // encodeURIComponent 不转 +，按字面保留
                String v = URLDecoder.decode(part.substring(i + 1).replace("+", "%2B"), StandardCharsets.UTF_8).trim();
                m.put(part.substring(0, i).trim(), v);
            } catch (IllegalArgumentException ignored) {
                // 编码不对的字段丢掉
            }
        }
        return m;
    }

    static String platformOf(String ua) {
        if (ua.contains("wechatdevtools")) {
            return "devtools";
        }
        if (ua.contains("iPhone") || ua.contains("iPad") || ua.contains("iPod")) {
            return "ios";
        }
        if (ua.contains("OpenHarmony") || ua.contains("HarmonyOS")) {
            return "harmony";
        }
        if (ua.contains("Android")) {
            return "android";
        }
        if (ua.contains("Windows")) {
            return "windows";
        }
        if (ua.contains("Macintosh") || ua.contains("Mac OS X")) {
            return "mac";
        }
        if (ua.contains("Linux")) {
            return "linux";
        }
        return null;
    }

    static String osOf(String ua) {
        Matcher m = IOS.matcher(ua);
        if (m.find()) {
            return (ua.contains("iPad") ? "iPadOS " : "iOS ") + m.group(1).replace('_', '.');
        }
        m = HARMONY.matcher(ua);
        if (m.find()) {
            return m.group(1) == null ? "HarmonyOS" : "HarmonyOS " + m.group(1);
        }
        m = ANDROID.matcher(ua);
        if (m.find()) {
            return "Android " + m.group(1);
        }
        m = WIN.matcher(ua);
        if (m.find()) {
            return switch (m.group(1)) {
                case "10.0" -> "Windows 10/11";
                case "6.3" -> "Windows 8.1";
                case "6.2" -> "Windows 8";
                case "6.1" -> "Windows 7";
                default -> "Windows NT " + m.group(1);
            };
        }
        m = MAC.matcher(ua);
        if (m.find()) {
            return "macOS " + m.group(1).replace('_', '.');
        }
        return null;
    }

    static String deviceOf(String ua) {
        if (ua.contains("iPad")) {
            return "iPad";
        }
        if (ua.contains("iPhone")) {
            return "iPhone";
        }
        Matcher m = ANDROID_MODEL.matcher(ua);
        if (m.find()) {
            String model = m.group(1).trim();
            // Chrome 精简 UA 的占位机型「K」、WebView 标记「wv」没有意义
            if (!model.isEmpty() && !"K".equals(model) && !"wv".equals(model)) {
                return model;
            }
        }
        if (ua.contains("Macintosh")) {
            return "Mac";
        }
        if (ua.contains("Windows")) {
            return "PC";
        }
        return null;
    }

    /** 客户端上报的品牌 + 型号；iOS 的 model 形如 iPhone 15 Pro&lt;iPhone16,1&gt;，去掉尖括号部分 */
    static String deviceOf(String brand, String model) {
        String m = model == null ? "" : model.replaceAll("<[^>]*>", "").trim();
        String b = brand == null ? "" : brand.trim();
        if (m.isEmpty()) {
            return null;
        }
        if (b.isEmpty() || b.equalsIgnoreCase("unknown") || m.toLowerCase().startsWith(b.toLowerCase())
                || (b.equalsIgnoreCase("apple") && (m.startsWith("iPhone") || m.startsWith("iPad") || m.startsWith("Mac")))) {
            return m;
        }
        return b + " " + m;
    }

    static String clientOf(String ua) {
        if (ua.contains("wechatdevtools")) {
            return "微信开发者工具";
        }
        Matcher m = WECHAT.matcher(ua);
        if (m.find()) {
            return "微信 " + m.group(1);
        }
        m = EDGE.matcher(ua);
        if (m.find()) {
            return "Edge " + m.group(1);
        }
        m = FIREFOX.matcher(ua);
        if (m.find()) {
            return "Firefox " + m.group(1);
        }
        m = CHROME.matcher(ua);
        if (m.find()) {
            return "Chrome " + m.group(1);
        }
        m = SAFARI.matcher(ua);
        if (m.find()) {
            return "Safari " + m.group(1);
        }
        return null;
    }

    private static String lower(String s) {
        return s == null ? null : s.toLowerCase();
    }

    static String cut(String s, int max) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
