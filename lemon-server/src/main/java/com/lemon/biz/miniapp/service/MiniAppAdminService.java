package com.lemon.biz.miniapp.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.entity.MiniAppModule;
import com.lemon.biz.miniapp.entity.UserWxBind;
import com.lemon.biz.miniapp.mapper.MiniAppMapper;
import com.lemon.biz.miniapp.mapper.MiniAppModuleMapper;
import com.lemon.biz.miniapp.mapper.UserWxBindMapper;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import com.lemon.biz.user.wx.WxMiniClient;
import com.lemon.common.BizException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理端「小程序管理」：小程序的微信配置（登录、虚拟支付、消息推送）和每个端显示哪些模块。
 * 密钥（AppSecret、AppKey、EncodingAESKey）只返回后 4 位，保存时留空表示不改；改 AppSecret 先向微信校验。
 */
@Service
@RequiredArgsConstructor
public class MiniAppAdminService {

    private static final String MSG_PATH = "/api/wx/message/";

    private final MiniAppMapper appMapper;
    private final MiniAppModuleMapper appModuleMapper;
    private final UserWxBindMapper bindMapper;
    private final PayOrderMapper orderMapper;
    private final MiniAppService miniApps;
    private final WxMiniClient wxMiniClient;

    /**
     * @param msgPath   消息推送 URL 的路径（前面加接口域名）；网页端为空
     * @param isDefault 默认小程序：老的消息推送地址 /api/wx/message 和没记 AppID 的老订单按它处理
     * @param bindCount 绑定了微信的用户数
     * @param brandName 用户端显示的名称；slogan / shareTitle / theme / serviceWechat / serviceNote 为空表示用系统参数
     */
    public record AppVO(Long id, String name, int type, String appid, String secret, String xpayOfferId, String xpayAppKey,
                        String xpaySandboxAppKey, int xpayEnv, String msgToken, String msgAesKey, boolean allModules,
                        List<Long> moduleIds, String msgPath, boolean isDefault, long bindCount, int sort,
                        String brandName, String slogan, String shareTitle, String theme, String serviceWechat,
                        String serviceNote, boolean mpPay, boolean mpActivation, boolean mpRestore, boolean mpAi,
                        boolean mpRecite) {
    }

    /** 密钥字段留空 = 不改；显示名称、标语、分享标题、主题、客服留空 = 用系统参数（品牌默认） */
    public record AppSave(@NotBlank(message = "请填写名称") @Size(max = 32, message = "名称最多 32 字") String name,
                          String appid, String secret, String xpayOfferId, String xpayAppKey, String xpaySandboxAppKey,
                          Integer xpayEnv, String msgToken, String msgAesKey, Boolean allModules, List<Long> moduleIds,
                          Integer sort,
                          @Size(max = 32, message = "显示名称最多 32 字") String brandName,
                          @Size(max = 20, message = "首页标语最多 20 字") String slogan,
                          @Size(max = 30, message = "分享标题最多 30 字") String shareTitle,
                          String theme,
                          @Size(max = 100, message = "客服说明最多 100 字") String serviceNote,
                          String serviceWechat, Boolean mpPay, Boolean mpActivation, Boolean mpRestore, Boolean mpAi,
                          Boolean mpRecite) {
    }

    public List<AppVO> list() {
        Long defaultId = miniApps.defaultMini().getId();
        return appMapper.selectList(Wrappers.<MiniApp>lambdaQuery().orderByAsc(MiniApp::getSort).orderByAsc(MiniApp::getId))
                .stream().map(a -> toVO(a, defaultId)).toList();
    }

    private AppVO toVO(MiniApp a, Long defaultId) {
        boolean mini = a.isMini();
        long binds = mini && a.getAppid() != null ? bindMapper.selectCount(Wrappers.<UserWxBind>lambdaQuery()
                .eq(UserWxBind::getAppid, a.getAppid())) : 0;
        return new AppVO(a.getId(), a.getName(), a.getType(), a.getAppid(), mask(a.getSecret()), a.getXpayOfferId(),
                mask(a.getXpayAppKey()), mask(a.getXpaySandboxAppKey()), a.getXpayEnv() == null ? 0 : a.getXpayEnv(),
                a.getMsgToken(), mask(a.getMsgAesKey()), a.showsAllModules(),
                List.copyOf(miniApps.pickedModuleIds(a)), mini && a.getAppid() != null ? MSG_PATH + a.getAppid() : null,
                mini && a.getId().equals(defaultId), binds, a.getSort() == null ? 0 : a.getSort(),
                a.getBrandName(), a.getSlogan(), a.getShareTitle(), a.getTheme(), a.getServiceWechat(), a.getServiceNote(),
                on(a.getMpPay()), on(a.getMpActivation()), on(a.getMpRestore()), on(a.getMpAi()),
                a.getMpRecite() == null || a.getMpRecite() == 1);
    }

    private static boolean on(Integer v) {
        return v != null && v == 1;
    }

    private static String mask(String v) {
        return v == null || v.isEmpty() ? "" : "****" + v.substring(Math.max(0, v.length() - 4));
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(AppSave req) {
        MiniApp a = new MiniApp();
        a.setType(MiniApp.TYPE_MINI);
        apply(a, req, true);
        appMapper.insert(a);
        saveModules(a.getId(), req.moduleIds());
        return a.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, AppSave req) {
        MiniApp a = BizException.notNull(appMapper.selectById(id), "小程序不存在");
        apply(a, req, false);
        appMapper.updateById(a);
        saveModules(a.getId(), req.moduleIds());
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        MiniApp a = BizException.notNull(appMapper.selectById(id), "小程序不存在");
        BizException.throwIf(!a.isMini(), "网页端不能删除");
        BizException.throwIf(hasOrders(a.getAppid()), "这个小程序有订单（查单、退款要用它的配置），不能删除");
        appMapper.deleteById(id);
        appModuleMapper.delete(Wrappers.<MiniAppModule>lambdaQuery().eq(MiniAppModule::getAppId, id));
    }

    private boolean hasOrders(String appid) {
        return appid != null && orderMapper.exists(Wrappers.<PayOrder>lambdaQuery().eq(PayOrder::getAppid, appid));
    }

    /** 校验并写入字段（网页端只改名称、排序和模块） */
    private void apply(MiniApp a, AppSave req, boolean create) {
        a.setName(req.name().trim());
        if (req.sort() != null) {
            a.setSort(req.sort());
        } else if (a.getSort() == null) {
            a.setSort(0);
        }
        boolean all = req.allModules() == null || req.allModules();
        a.setAllModules(all ? 1 : 0);
        BizException.throwIf(!all && (req.moduleIds() == null || req.moduleIds().isEmpty()), "请至少勾选一个模块");

        // 显示和客服：留空 = 用系统参数
        a.setBrandName(blankToNull(req.brandName()));
        a.setSlogan(blankToNull(req.slogan()));
        String theme = MiniApp.trim(req.theme());
        BizException.throwIf(!theme.isEmpty() && !theme.matches(THEME), "主题请选择预设主题，或填写 #RRGGBB 格式的主色");
        a.setTheme(theme.isEmpty() ? null : theme);
        String wechat = MiniApp.trim(req.serviceWechat());
        BizException.throwIf(!wechat.matches("^[A-Za-z0-9_-]{0,40}$"), "客服微信号只能包含字母、数字、下划线和横线");
        a.setServiceWechat(wechat.isEmpty() ? null : wechat);
        a.setServiceNote(blankToNull(req.serviceNote()));
        if (!a.isMini()) {
            return;
        }
        a.setShareTitle(blankToNull(req.shareTitle()));
        a.setMpPay(Boolean.TRUE.equals(req.mpPay()) ? 1 : 0);
        a.setMpActivation(Boolean.TRUE.equals(req.mpActivation()) ? 1 : 0);
        a.setMpRestore(Boolean.TRUE.equals(req.mpRestore()) ? 1 : 0);
        a.setMpAi(Boolean.TRUE.equals(req.mpAi()) ? 1 : 0);
        // 默认显示；不传（老页面）不改
        if (req.mpRecite() != null) {
            a.setMpRecite(req.mpRecite() ? 1 : 0);
        } else if (a.getMpRecite() == null) {
            a.setMpRecite(1);
        }

        String appid = MiniApp.trim(req.appid());
        BizException.throwIf(!MiniAppService.APPID.matcher(appid).matches(), "AppID 是 wx 开头的 18 位字符");
        if (!appid.equals(a.getAppid())) {
            BizException.throwIf(appMapper.exists(Wrappers.<MiniApp>lambdaQuery().eq(MiniApp::getAppid, appid)),
                    "这个 AppID 已经添加过了");
            if (!create) {
                BizException.throwIf(hasOrders(a.getAppid()) || bindMapper.exists(Wrappers.<UserWxBind>lambdaQuery()
                        .eq(UserWxBind::getAppid, a.getAppid())), "这个小程序已有用户绑定或订单，AppID 不能改");
            }
            a.setAppid(appid);
        }

        String secret = MiniApp.trim(req.secret());
        if (!secret.isEmpty()) {
            BizException.throwIf(!secret.matches("^[0-9A-Za-z]{32}$"), "AppSecret 是 32 位字母和数字");
            wxMiniClient.verify(appid, secret);
            a.setSecret(secret);
        }

        String offerId = MiniApp.trim(req.xpayOfferId());
        BizException.throwIf(!offerId.matches("^[0-9A-Za-z]{0,32}$"), "OfferID 是一串数字，在虚拟支付 → 基本配置里复制");
        a.setXpayOfferId(offerId.isEmpty() ? null : offerId);
        a.setXpayAppKey(key(req.xpayAppKey(), a.getXpayAppKey(), "^[0-9A-Za-z]{16,64}$",
                "现网 AppKey 是字母和数字，在虚拟支付 → 基本配置里复制"));
        a.setXpaySandboxAppKey(key(req.xpaySandboxAppKey(), a.getXpaySandboxAppKey(), "^[0-9A-Za-z]{16,64}$",
                "沙箱 AppKey 是字母和数字，在虚拟支付 → 基本配置里复制"));
        a.setXpayEnv(req.xpayEnv() != null && req.xpayEnv() == 1 ? 1 : 0);

        String token = MiniApp.trim(req.msgToken());
        BizException.throwIf(!token.matches("^([0-9A-Za-z]{3,32})?$"), "消息推送 Token 是 3~32 位字母和数字");
        a.setMsgToken(token.isEmpty() ? null : token);
        a.setMsgAesKey(key(req.msgAesKey(), a.getMsgAesKey(), "^[0-9A-Za-z]{43}$", "EncodingAESKey 是 43 位字母和数字"));
    }

    /** 和系统参数 app.theme 的取值一致：预设主题名或 #RRGGBB */
    private static final String THEME = "^(paper|sky|indigo|teal|amber|rose|violet|coffee|graphite)$|^#[0-9a-fA-F]{6}$";

    private static String blankToNull(String v) {
        String t = MiniApp.trim(v);
        return t.isEmpty() ? null : t;
    }

    /** 密钥：留空不改，填了就校验格式后覆盖 */
    private static String key(String input, String old, String regex, String hint) {
        String v = MiniApp.trim(input);
        if (v.isEmpty()) {
            return old;
        }
        BizException.throwIf(!v.matches(regex), hint);
        return v;
    }

    private void saveModules(Long appId, List<Long> moduleIds) {
        appModuleMapper.delete(Wrappers.<MiniAppModule>lambdaQuery().eq(MiniAppModule::getAppId, appId));
        if (moduleIds == null) {
            return;
        }
        Set<Long> ids = new LinkedHashSet<>(moduleIds);
        for (Long moduleId : ids) {
            if (moduleId == null) {
                continue;
            }
            MiniAppModule m = new MiniAppModule();
            m.setAppId(appId);
            m.setModuleId(moduleId);
            appModuleMapper.insert(m);
        }
    }
}
