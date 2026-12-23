package com.lemon.biz.operation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.operation.entity.SysConfig;
import com.lemon.biz.operation.mapper.SysConfigMapper;
import com.lemon.common.BizException;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 系统参数。参数项由迁移脚本初始化，管理端只能改值，不能增删；每个参数在 RULES 里登记取值校验。
 */
@Service
@RequiredArgsConstructor
public class SysConfigService {

    public static final String WRONG_REMOVE_STREAK = "wrong.remove.streak";
    /** 用户端主题配色：预设名（与用户端 utils/theme.ts 一致）或自定义主色 #RRGGBB */
    public static final String APP_THEME = "app.theme";
    public static final String DEFAULT_THEME = "paper";
    /** 客服微信号、客服说明（如服务时间） */
    public static final String SERVICE_WECHAT = "app.service_wechat";
    public static final String SERVICE_NOTE = "app.service_note";
    /** 小程序是否显示激活码入口：1 显示 / 0 隐藏（网页端始终显示） */
    public static final String MP_ACTIVATION = "app.mp_activation";
    /** 小程序是否显示「恢复老系统错题」入口：1 显示 / 0 隐藏（网页端始终显示） */
    public static final String MP_RESTORE = "app.mp_restore";
    /** 用户端首页标语、小程序分享标题：留空时用构建时品牌配置包（brands/）里的默认值 */
    public static final String HOME_SLOGAN = "app.home_slogan";
    public static final String SHARE_TITLE = "app.share_title";
    /**
     * 以下 wx.* 是老版本的小程序配置，已搬到后台「小程序管理」（mini_app 表，见 MiniAppBootstrap）。
     * 保留在库里供回滚老版本用，后台列表不再显示、也不能改。
     */
    public static final String WX_APPID = "wx.appid";
    public static final String WX_SECRET = "wx.secret";
    /** 小程序是否显示购买入口：1 显示 / 0 隐藏（网页端不能购买） */
    public static final String MP_PAY = "app.mp_pay";
    /** 支付后多少天内可以申请退款（0 = 不开放用户申请） */
    public static final String REFUND_DAYS = "app.refund_days";
    /** 虚拟支付：OfferID、现网 / 沙箱 AppKey、当前环境（0 现网 1 沙箱） */
    public static final String XPAY_OFFER_ID = "wx.xpay_offer_id";
    public static final String XPAY_APP_KEY = "wx.xpay_app_key";
    public static final String XPAY_SANDBOX_APP_KEY = "wx.xpay_sandbox_app_key";
    public static final String XPAY_ENV = "wx.xpay_env";
    /** 小程序消息推送的 Token、EncodingAESKey（安全模式解密用） */
    public static final String WX_MSG_TOKEN = "wx.msg_token";
    public static final String WX_MSG_AES_KEY = "wx.msg_aes_key";
    /** AI 解析：DeepSeek API Key（留空 = 关闭）、模型、每人每天限额、单价（元 / 百万 tokens，高峰价） */
    public static final String AI_API_KEY = "ai.deepseek_api_key";
    public static final String AI_MODEL = "ai.model";
    public static final String AI_DAILY_LIMIT = "ai.daily_limit";
    public static final String AI_PRICE_INPUT_HIT = "ai.price_input_hit";
    public static final String AI_PRICE_INPUT_MISS = "ai.price_input_miss";
    public static final String AI_PRICE_OUTPUT = "ai.price_output";
    /** 短信单价（元 / 条），数据统计估算短信费用用；留空 = 没填 */
    public static final String SMS_PRICE = "sms.price";
    /** 短信剩余条数（管理员按 Spug 余量填，每成功发一条减 1；留空 = 不统计）、降到多少条时飞书告警 */
    public static final String SMS_REMAINING = "sms.remaining";
    public static final String SMS_ALERT_THRESHOLD = "sms.alert_threshold";
    /** 密钥类参数：列表里只返回后 4 位，管理端只能覆盖、不能读出原值 */
    private static final java.util.Set<String> SECRET_KEYS = java.util.Set.of(WX_SECRET, XPAY_APP_KEY, XPAY_SANDBOX_APP_KEY,
            WX_MSG_AES_KEY, AI_API_KEY);
    private static final String PRICE = "^(0|[1-9][0-9]{0,3})(\\.[0-9]{1,4})?$";
    private static final String PRICE_HINT = "请填写单价（元 / 百万 tokens），如 2 或 0.04";

    private record Rule(Predicate<String> check, String hint) {
    }

    private static final Map<String, Rule> RULES = Map.ofEntries(
            Map.entry(MP_ACTIVATION, new Rule(v -> v.matches("^[01]$"), "请填 1（显示）或 0（隐藏）")),
            Map.entry(MP_RESTORE, new Rule(v -> v.matches("^[01]$"), "请填 1（显示）或 0（隐藏）")),
            Map.entry(WRONG_REMOVE_STREAK, new Rule(v -> v.matches("^([1-9]|10)$"), "请输入 1~10 的整数")),
            Map.entry("app.trial_questions", new Rule(v -> v.matches("^([0-9]|[1-9][0-9]|100)$"), "请输入 0~100 的整数")),
            Map.entry(SERVICE_WECHAT, new Rule(v -> v.matches("^[A-Za-z0-9_-]{0,40}$"), "微信号只能包含字母、数字、下划线和横线")),
            Map.entry(SERVICE_NOTE, new Rule(v -> v.length() <= 100, "最多 100 字")),
            Map.entry("notify.feishu_webhook", new Rule(v -> v.isEmpty() || v.matches("^https://open\\.(feishu\\.cn|larksuite\\.com)/open-apis/bot/v2/hook/[A-Za-z0-9-]+$"),
                    "请填写飞书群机器人的 webhook 地址（https://open.feishu.cn/open-apis/bot/v2/hook/...）")),
            Map.entry("notify.feishu_secret", new Rule(v -> v.length() <= 100, "最多 100 字")),
            Map.entry("notify.pay_order", new Rule(v -> v.matches("^[01]$"), "请填 1（推送）或 0（不推送）")),
            Map.entry("app.register_gift_until", new Rule(SysConfigService::isDateOrEmpty, "请填写日期，格式 2027-01-01；留空表示不赠送")),
            Map.entry("app.register_gift_modules", new Rule(v -> v.length() <= 200, "最多 200 字")),
            Map.entry(HOME_SLOGAN, new Rule(v -> v.length() <= 20, "最多 20 字")),
            Map.entry(SHARE_TITLE, new Rule(v -> v.length() <= 30, "最多 30 字")),
            Map.entry(APP_THEME, new Rule(v -> v.matches("^(paper|sky|indigo|teal|amber|rose|violet|coffee|graphite)$|^#[0-9a-fA-F]{6}$"),
                    "请选择预设主题，或填写 #RRGGBB 格式的主色")),
            Map.entry(WX_APPID, new Rule(v -> v.matches("^(wx[0-9a-z]{16})?$"), "AppID 是 wx 开头的 18 位字符")),
            Map.entry(WX_SECRET, new Rule(v -> v.matches("^[0-9A-Za-z]{32}$"), "AppSecret 是 32 位字母和数字")),
            Map.entry(MP_PAY, new Rule(v -> v.matches("^[01]$"), "请填 1（显示）或 0（隐藏）")),
            Map.entry(REFUND_DAYS, new Rule(v -> v.matches("^([0-9]|[1-9][0-9]|[12][0-9]{2}|3[0-5][0-9]|36[0-5])$"),
                    "请输入 0~365 的整数（微信只能退 365 天内的订单）")),
            Map.entry(XPAY_OFFER_ID, new Rule(v -> v.matches("^[0-9A-Za-z]{0,32}$"), "OfferID 是一串数字，在虚拟支付 → 基本配置里复制")),
            Map.entry(XPAY_APP_KEY, new Rule(v -> v.matches("^[0-9A-Za-z]{16,64}$"), "AppKey 是字母和数字，在虚拟支付 → 基本配置里复制")),
            Map.entry(XPAY_SANDBOX_APP_KEY, new Rule(v -> v.matches("^[0-9A-Za-z]{16,64}$"), "AppKey 是字母和数字，在虚拟支付 → 基本配置里复制")),
            Map.entry(XPAY_ENV, new Rule(v -> v.matches("^[01]$"), "请填 0（现网）或 1（沙箱）")),
            Map.entry("dist.min_withdraw", new Rule(v -> v.matches("^[1-9][0-9]{0,4}$"), "请输入 1~99999 的整数（元）")),
            Map.entry(WX_MSG_TOKEN, new Rule(v -> v.matches("^([0-9A-Za-z]{3,32})?$"), "Token 是 3~32 位字母和数字")),
            Map.entry(WX_MSG_AES_KEY, new Rule(v -> v.matches("^[0-9A-Za-z]{43}$"), "EncodingAESKey 是 43 位字母和数字")),
            Map.entry(AI_API_KEY, new Rule(v -> v.isEmpty() || v.matches("^sk-[0-9A-Za-z_-]{16,120}$"), "API Key 以 sk- 开头；留空表示关闭 AI 解析")),
            Map.entry(AI_MODEL, new Rule(v -> v.matches("^[0-9A-Za-z._-]{1,64}$"), "请填写 DeepSeek 的模型名，如 deepseek-flash")),
            Map.entry(AI_DAILY_LIMIT, new Rule(v -> v.matches("^([0-9]|[1-9][0-9]{1,3})$"), "请输入 0~9999 的整数，0 表示不限")),
            Map.entry(AI_PRICE_INPUT_HIT, new Rule(v -> v.matches(PRICE), PRICE_HINT)),
            Map.entry(AI_PRICE_INPUT_MISS, new Rule(v -> v.matches(PRICE), PRICE_HINT)),
            Map.entry(AI_PRICE_OUTPUT, new Rule(v -> v.matches(PRICE), PRICE_HINT)),
            Map.entry(SMS_PRICE, new Rule(v -> v.isEmpty() || v.matches("^(0|[1-9][0-9]?)(\\.[0-9]{1,4})?$"),
                    "请填写每条短信的价格（元），如 0.05；留空表示不算费用")),
            Map.entry(SMS_REMAINING, new Rule(v -> v.matches("^(0|[1-9][0-9]{0,7})?$"), "请填写剩余条数（整数），如 2000；留空表示不统计")),
            Map.entry(SMS_ALERT_THRESHOLD, new Rule(v -> v.matches("^(0|[1-9][0-9]{0,5})$"), "请填写 0~999999 的整数，如 100")));

    private final SysConfigMapper mapper;

    private static boolean isDateOrEmpty(String v) {
        if (v.isEmpty()) {
            return true;
        }
        try {
            java.time.LocalDate.parse(v);
            return true;
        } catch (java.time.format.DateTimeParseException e) {
            return false;
        }
    }

    /** 已搬到「小程序管理」的小程序功能开关（每个小程序单独设置） */
    private static final java.util.Set<String> MOVED_SWITCHES = java.util.Set.of(MP_PAY, MP_ACTIVATION, MP_RESTORE);

    /** 已搬到「小程序管理」的老参数（wx.* 和小程序功能开关）：列表不显示、不能再改，留着只为回滚 */
    public static boolean movedToMiniApp(String key) {
        return key != null && (key.startsWith("wx.") || MOVED_SWITCHES.contains(key));
    }

    /** 管理端列表：密钥类参数只返回后 4 位（如 ****a1b2），未设置时为空；不含已搬到「小程序管理」的 wx.* */
    public List<SysConfig> list() {
        List<SysConfig> list = mapper.selectList(Wrappers.<SysConfig>lambdaQuery()
                .notLikeRight(SysConfig::getConfigKey, "wx.").notIn(SysConfig::getConfigKey, MOVED_SWITCHES)
                .orderByAsc(SysConfig::getId));
        for (SysConfig c : list) {
            String v = c.getConfigValue();
            if (SECRET_KEYS.contains(c.getConfigKey()) && v != null && !v.isEmpty()) {
                c.setConfigValue("****" + v.substring(Math.max(0, v.length() - 4)));
            }
        }
        return list;
    }

    public static boolean isSecret(String key) {
        return SECRET_KEYS.contains(key);
    }

    public void update(String key, String value) {
        BizException.throwIf(movedToMiniApp(key), "小程序配置已移到「小程序管理」页面");
        SysConfig config = BizException.notNull(mapper.selectOne(
                Wrappers.<SysConfig>lambdaQuery().eq(SysConfig::getConfigKey, key)), "参数不存在");
        String v = value == null ? "" : value.trim();
        Rule rule = RULES.get(key);
        BizException.throwIf(rule != null && !rule.check().test(v), rule == null ? "" : rule.hint());
        config.setConfigValue(v);
        mapper.updateById(config);
    }

    public String getString(String key, String defaultValue) {
        SysConfig config = mapper.selectOne(Wrappers.<SysConfig>lambdaQuery().eq(SysConfig::getConfigKey, key));
        return config == null || config.getConfigValue().isBlank() ? defaultValue : config.getConfigValue();
    }

    public int getInt(String key, int defaultValue) {
        SysConfig config = mapper.selectOne(Wrappers.<SysConfig>lambdaQuery().eq(SysConfig::getConfigKey, key));
        try {
            return config == null ? defaultValue : Integer.parseInt(config.getConfigValue());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
