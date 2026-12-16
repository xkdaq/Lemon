package com.lemon.biz.miniapp.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.mapper.MiniAppMapper;
import com.lemon.biz.miniapp.mapper.UserWxBindMapper;
import com.lemon.biz.operation.service.SysConfigService;
import com.lemon.biz.pay.entity.PayOrder;
import com.lemon.biz.pay.mapper.PayOrderMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 升级到多小程序：还没有任何小程序、但以前配过小程序（系统参数 wx.* 或环境变量 WX_APPID / WX_SECRET）时，
 * 启动时自动建一个小程序，把 AppID、AppSecret、虚拟支付、消息推送配置搬过去，
 * 再把用户原来绑的微信搬到 user_wx_bind、给老订单补上 AppID。只做一次（有小程序后不再执行）。
 * <p>
 * 系统参数里的 wx.* 保留不删（后台不再显示），回滚到老版本时还能用。
 */
@Slf4j
@Component
public class MiniAppBootstrap implements ApplicationRunner {

    private final MiniAppMapper appMapper;
    private final UserWxBindMapper bindMapper;
    private final PayOrderMapper orderMapper;
    private final SysConfigService configService;
    private final TransactionTemplate tx;
    private final com.lemon.config.BrandProperties brand;
    private final String envAppid;
    private final String envSecret;

    public MiniAppBootstrap(MiniAppMapper appMapper, UserWxBindMapper bindMapper, PayOrderMapper orderMapper,
                            SysConfigService configService, TransactionTemplate tx, com.lemon.config.BrandProperties brand,
                            @Value("${lemon.wx.appid:}") String envAppid,
                            @Value("${lemon.wx.secret:}") String envSecret) {
        this.appMapper = appMapper;
        this.bindMapper = bindMapper;
        this.orderMapper = orderMapper;
        this.configService = configService;
        this.tx = tx;
        this.brand = brand;
        this.envAppid = envAppid == null ? "" : envAppid.trim();
        this.envSecret = envSecret == null ? "" : envSecret.trim();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (appMapper.exists(Wrappers.<MiniApp>lambdaQuery().eq(MiniApp::getType, MiniApp.TYPE_MINI))) {
            return;
        }
        String appid = config(SysConfigService.WX_APPID, envAppid);
        if (appid.isEmpty()) {
            return;
        }
        tx.executeWithoutResult(s -> {
            MiniApp m = new MiniApp();
            m.setName(brand.getName());
            m.setType(MiniApp.TYPE_MINI);
            m.setAppid(appid);
            m.setSecret(blankToNull(config(SysConfigService.WX_SECRET, envSecret)));
            m.setXpayOfferId(blankToNull(config(SysConfigService.XPAY_OFFER_ID, "")));
            m.setXpayAppKey(blankToNull(config(SysConfigService.XPAY_APP_KEY, "")));
            m.setXpaySandboxAppKey(blankToNull(config(SysConfigService.XPAY_SANDBOX_APP_KEY, "")));
            m.setXpayEnv(configService.getInt(SysConfigService.XPAY_ENV, 0) == 1 ? 1 : 0);
            m.setMsgToken(blankToNull(config(SysConfigService.WX_MSG_TOKEN, "")));
            m.setMsgAesKey(blankToNull(config(SysConfigService.WX_MSG_AES_KEY, "")));
            m.setAllModules(1);
            // 购买 / 激活码 / 恢复错题入口沿用原系统参数
            m.setMpPay("1".equals(config(SysConfigService.MP_PAY, "0")) ? 1 : 0);
            m.setMpActivation("1".equals(config(SysConfigService.MP_ACTIVATION, "0")) ? 1 : 0);
            m.setMpRestore("1".equals(config(SysConfigService.MP_RESTORE, "0")) ? 1 : 0);
            m.setSort(1);
            appMapper.insert(m);
            int binds = bindMapper.copyFromAppUser(appid);
            int orders = orderMapper.update(null, Wrappers.<PayOrder>lambdaUpdate()
                    .set(PayOrder::getAppid, appid).isNull(PayOrder::getAppid));
            log.info("已把原小程序配置搬到「小程序管理」：AppID {}，搬过去 {} 个微信绑定，{} 个订单补上 AppID", appid, binds, orders);
        });
    }

    private String config(String key, String fallback) {
        return configService.getString(key, fallback).trim();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
