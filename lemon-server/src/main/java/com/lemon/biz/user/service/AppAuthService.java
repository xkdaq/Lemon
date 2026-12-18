package com.lemon.biz.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.access.service.ActivationService;
import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.entity.UserWxBind;
import com.lemon.biz.miniapp.mapper.UserWxBindMapper;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.login.AppLoginLog;
import com.lemon.biz.user.login.LoginLogService;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.biz.user.sms.SmsCodeService;
import com.lemon.biz.user.sms.SmsLog;
import com.lemon.biz.user.wx.WxMiniClient;
import com.lemon.common.BizException;
import com.lemon.common.Status;
import com.lemon.security.StpAppUtil;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户端登录注册。主推「账号 + 密码」登录，短信只在注册和找回密码时发（省短信费）。
 * <p>
 * 账号模型：<b>手机号是唯一身份</b>，一个手机号只对应一个账号；用户名（自动分配、不可改）、密码、微信 openid
 * 都只是这个账号的登录方式。
 * <ul>
 *   <li>Web：注册 = 手机号 + 短信验证码 + 设置密码；登录 = 手机号或用户名 + 密码；
 *       忘记密码用短信验证码重置，也可以找后台重置</li>
 *   <li>小程序：首次用账号密码登录（或短信注册 / 找回密码）时绑定微信 openid，以后打开小程序静默登录。
 *       有多个小程序时每个小程序各绑一条（user_wx_bind），互不影响。详见 docs/账号与登录.md</li>
 *   <li>早期「手机号 + 密码」注册时没验证手机号（phone_verified = 0），可能被人抢注；
 *       真正的机主用「忘记密码」验证手机号后，密码被重置、其他设备全部下线，账号归验证过的人</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppAuthService {

    /** Web 注册来源 */
    private static final int FROM_WEB = 1;
    /** 小程序注册来源 */
    private static final int FROM_MINI = 2;
    private static final String PHONE_REGEX = "^1[3-9]\\d{9}$";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final SmsCodeService smsCodeService;
    private final ActivationService activationService;
    private final WxMiniClient wxMiniClient;
    private final MiniAppService miniApps;
    private final UserWxBindMapper bindMapper;
    private final com.lemon.biz.dist.service.DistService distService;
    private final LoginLogService loginLog;

    /** 发验证码。register：注册（手机号不能已注册）；reset：找回密码（手机号必须已注册） */
    public void sendCode(String phone, String purpose, String ip) {
        AppUser user = findByPhone(phone);
        if ("register".equals(purpose)) {
            BizException.throwIf(user != null, "该手机号已注册，请直接登录");
            smsCodeService.send(phone, SmsLog.SCENE_REGISTER, ip);
        } else {
            BizException.throwIf(user == null, "该手机号还没有注册");
            smsCodeService.send(phone, SmsLog.SCENE_RESET, ip);
        }
    }

    /** 注册：手机号 + 验证码 + 密码，注册后自动登录；按系统参数赠送模块（app.register_gift_modules 到 app.register_gift_until） */
    @Transactional(rollbackFor = Exception.class)
    public String register(String phone, String code, String password, String nickname, String wxCode) {
        return register(phone, code, password, nickname, wxCode, null);
    }

    /** inviterCode：分销用户的邀请码（从分享卡片 / 小程序码 / 邀请链接带进来），有效就绑定邀请人，绑定后不变 */
    @Transactional(rollbackFor = Exception.class)
    public String register(String phone, String code, String password, String nickname, String wxCode, String inviterCode) {
        BizException.throwIf(findByPhone(phone) != null, "该手机号已注册，请直接登录");
        smsCodeService.verify(phone, code);
        AppUser user = new AppUser();
        user.setPhone(phone);
        user.setPhoneVerified(1);
        user.setPassword(passwordEncoder.encode(password));
        user.setNickname(nickname != null && !nickname.isBlank() ? nickname.trim() : defaultNickname(phone));
        // 小程序登录页注册会带 wxCode（H5 不带），据此区分注册来源
        user.setRegisterFrom(wxCode != null && !wxCode.isBlank() ? FROM_MINI : FROM_WEB);
        user.setRegisterAppId(currentAppId());
        bindInviter(user, inviterCode);
        user.setStatus(Status.ON);
        user.setLastLoginAt(LocalDateTime.now());
        insertWithUsername(user);
        activationService.grantRegister(user.getId());
        bindWx(user.getId(), wxCode);
        loginLog.record(user.getId(), AppLoginLog.METHOD_REGISTER);
        StpAppUtil.login(user.getId());
        return StpAppUtil.token();
    }

    /** 找回密码：手机号 + 验证码 + 新密码；其他设备全部下线，当前设备直接登录 */
    @Transactional(rollbackFor = Exception.class)
    public String resetPassword(String phone, String code, String password, String wxCode) {
        AppUser user = BizException.notNull(findByPhone(phone), "该手机号还没有注册");
        smsCodeService.verify(phone, code);
        BizException.throwIf(user.getStatus() != Status.ON, "账号已被禁用");
        userMapper.update(null, Wrappers.<AppUser>lambdaUpdate()
                .set(AppUser::getPassword, passwordEncoder.encode(password))
                .set(AppUser::getPhoneVerified, 1)
                .set(AppUser::getMustChangePassword, 0)
                .set(AppUser::getLastLoginAt, LocalDateTime.now())
                .eq(AppUser::getId, user.getId()));
        StpAppUtil.LOGIC.logout(user.getId());
        bindWx(user.getId(), wxCode);
        loginLog.record(user.getId(), AppLoginLog.METHOD_RESET);
        StpAppUtil.login(user.getId());
        return StpAppUtil.token();
    }

    /** 账号密码登录：账号可以是手机号或用户名 */
    public String login(String account, String password, String wxCode) {
        String a = account.trim();
        AppUser user = a.matches(PHONE_REGEX) ? findByPhone(a)
                : userMapper.selectOne(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getUsername, a.toLowerCase()));
        if (user == null || user.getPassword() == null || !passwordEncoder.matches(password, user.getPassword())) {
            throw new BizException(user != null && user.getPassword() == null
                    ? "该账号还没有设置密码，请点「忘记密码」设置" : "账号或密码错误");
        }
        BizException.throwIf(user.getStatus() != Status.ON, "账号已被禁用");
        touchLogin(user.getId());
        bindWx(user.getId(), wxCode);
        loginLog.record(user.getId(), AppLoginLog.METHOD_PASSWORD);
        StpAppUtil.login(user.getId());
        return StpAppUtil.token();
    }

    /**
     * 小程序里用账号密码登录 / 注册 / 找回密码成功后，把这个微信绑到该账号上，以后打开小程序就静默登录。
     * 这个微信之前绑在别的账号上：以最后一次登录为准改绑（用户输对了密码或验证了手机号，能证明账号是他的）。
     * 只影响当前这个小程序的绑定，其他小程序的不动。
     * 绑定失败（微信接口异常等）不影响这次登录，只是下次还要手动登录。
     */
    private void bindWx(Long userId, String wxCode) {
        if (wxCode == null || wxCode.isBlank()) {
            return;
        }
        try {
            MiniApp app = miniApps.wxApp();
            bind(userId, app, wxMiniClient.code2Session(app, wxCode));
        } catch (RuntimeException e) {
            log.warn("绑定小程序 openid 失败 userId={}：{}", userId, e.getMessage());
        }
    }

    /** 把这个小程序里的微信绑到账号上：先解除它在别的账号上的绑定，账号在这个小程序原来绑的换成新的 */
    private void bind(Long userId, MiniApp app, WxMiniClient.Session session) {
        String appid = MiniApp.trim(app.getAppid());
        bindMapper.delete(Wrappers.<UserWxBind>lambdaQuery().eq(UserWxBind::getAppid, appid)
                .eq(UserWxBind::getOpenid, session.openid()).ne(UserWxBind::getUserId, userId));
        UserWxBind existing = bindMapper.selectOne(Wrappers.<UserWxBind>lambdaQuery()
                .eq(UserWxBind::getUserId, userId).eq(UserWxBind::getAppid, appid));
        if (existing == null) {
            UserWxBind b = new UserWxBind();
            b.setUserId(userId);
            b.setAppid(appid);
            b.setOpenid(session.openid());
            b.setUnionid(session.unionid());
            bindMapper.insert(b);
        } else if (!session.openid().equals(existing.getOpenid())
                || (session.unionid() != null && !session.unionid().equals(existing.getUnionid()))) {
            existing.setOpenid(session.openid());
            if (session.unionid() != null) {
                existing.setUnionid(session.unionid());
            }
            bindMapper.updateById(existing);
        }
    }

    /**
     * 小程序静默登录：wx.login 的 code 换 openid，绑过账号就直接登录；没绑过返回 null，前端再让用户授权手机号。
     */
    public String wxSilentLogin(String code) {
        MiniApp app = miniApps.wxApp();
        WxMiniClient.Session session = wxMiniClient.code2Session(app, code);
        AppUser user = findByOpenid(app, session.openid());
        if (user == null || user.getStatus() != Status.ON) {
            return null;
        }
        touchLogin(user.getId());
        loginLog.record(user.getId(), AppLoginLog.METHOD_WX_SILENT);
        StpAppUtil.login(user.getId());
        return StpAppUtil.token();
    }

    /**
     * 小程序授权手机号登录（规则见 docs/账号与登录.md）。
     * 手机号快速验证只对「已认证的非个人主体」开放，现在的小程序是个人主体，前端没有启用这个入口；
     * 以后换成企业主体可以直接用。
     * <ul>
     *   <li>这个微信已绑在别的手机号账号上：不自动改绑，提示用原手机号授权</li>
     *   <li>手机号已有账号（含 Web 注册的）：绑定 openid（换了微信号以手机号为准，旧微信号不能再静默登录），
     *       手机号标记已验证；之前没验证过手机号的（可能被抢注），旧密码作废、其他设备全部下线</li>
     *   <li>没有账号：新建（没有密码，分配用户名，赠送注册礼包）</li>
     * </ul>
     */
    @Transactional(rollbackFor = Exception.class)
    public String wxLogin(String code, String phoneCode) {
        return wxLogin(code, phoneCode, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public String wxLogin(String code, String phoneCode, String inviterCode) {
        MiniApp app = miniApps.wxApp();
        WxMiniClient.Session session = wxMiniClient.code2Session(app, code);
        String phone = wxMiniClient.phoneNumber(app, phoneCode);
        BizException.throwIf(!phone.matches(PHONE_REGEX), "暂不支持该手机号，请使用中国大陆手机号");

        AppUser bound = findByOpenid(app, session.openid());
        if (bound != null && !phone.equals(bound.getPhone())) {
            throw new BizException("该微信已绑定手机号 " + maskPhone(bound.getPhone()) + "，请用这个手机号授权登录");
        }

        AppUser user = findByPhone(phone);
        int method = AppLoginLog.METHOD_WX_PHONE;
        if (user == null) {
            method = AppLoginLog.METHOD_WX_REGISTER;
            user = new AppUser();
            user.setPhone(phone);
            user.setPhoneVerified(1);
            user.setNickname(defaultNickname(phone));
            user.setRegisterFrom(FROM_MINI);
            user.setRegisterAppId(app.getId());
            bindInviter(user, inviterCode);
            user.setStatus(Status.ON);
            user.setLastLoginAt(LocalDateTime.now());
            insertWithUsername(user);
            bind(user.getId(), app, session);
            activationService.grantRegister(user.getId());
        } else {
            BizException.throwIf(user.getStatus() != Status.ON, "账号已被禁用");
            boolean unverified = user.getPhoneVerified() == null || user.getPhoneVerified() != 1;
            var update = Wrappers.<AppUser>lambdaUpdate()
                    .set(AppUser::getPhoneVerified, 1)
                    .set(AppUser::getLastLoginAt, LocalDateTime.now())
                    .eq(AppUser::getId, user.getId());
            if (unverified) {
                // 手机号第一次被验证：账号归机主，抢注者设的密码作废
                update.set(AppUser::getPassword, null).set(AppUser::getMustChangePassword, 0);
            }
            userMapper.update(null, update);
            bind(user.getId(), app, session);
            if (unverified) {
                StpAppUtil.LOGIC.logout(user.getId());
            }
        }
        loginLog.record(user.getId(), method);
        StpAppUtil.login(user.getId());
        return StpAppUtil.token();
    }

    /**
     * 登录状态下设置 / 修改密码：已有密码要验证原密码；还没有密码的（小程序授权登录的用户）直接设置。
     * 改完其他设备下线，当前设备保持登录。
     */
    public void changePassword(String oldPassword, String newPassword) {
        AppUser user = current();
        if (user.getPassword() != null) {
            BizException.throwIf(oldPassword == null || !passwordEncoder.matches(oldPassword, user.getPassword()),
                    "原密码不正确");
        }
        userMapper.update(null, Wrappers.<AppUser>lambdaUpdate()
                .set(AppUser::getPassword, passwordEncoder.encode(newPassword))
                .set(AppUser::getMustChangePassword, 0)
                .eq(AppUser::getId, user.getId()));
        kickOthers(user.getId(), StpAppUtil.token());
    }

    public void updateNickname(String nickname) {
        String n = nickname == null ? "" : nickname.trim();
        BizException.throwIf(n.isEmpty(), "昵称不能为空");
        AppUser update = new AppUser();
        update.setId(StpAppUtil.userId());
        update.setNickname(n);
        userMapper.updateById(update);
    }

    public AppUser current() {
        AppUser user = BizException.notNull(userMapper.selectById(StpAppUtil.userId()), "用户不存在");
        user.setHasPassword(user.getPassword() != null);
        return user;
    }

    /**
     * 插入新用户并分配用户名（lemon + 6 位随机数字，不会和补发的 lemon0000xx 撞），撞号就换一个重试。
     * 小程序首次授权登录建账号时也用这个方法。
     */
    /** 新用户注册时绑定邀请人（只对新用户，邀请码对应启用中的分销用户才绑定） */
    private void bindInviter(AppUser user, String inviterCode) {
        Long inviter = distService.resolveInviter(inviterCode);
        if (inviter != null) {
            user.setInviterId(inviter);
            user.setInvitedAt(LocalDateTime.now().withNano(0));
        }
    }

    void insertWithUsername(AppUser user) {
        for (int i = 0; ; i++) {
            user.setUsername("lemon" + (100000 + RANDOM.nextInt(900000)));
            try {
                userMapper.insert(user);
                return;
            } catch (DuplicateKeyException e) {
                // 手机号重复（并发注册）直接报错；用户名重复换一个再试
                BizException.throwIf(findByPhone(user.getPhone()) != null, "该手机号已注册，请直接登录");
                BizException.throwIf(i >= 9, "注册人数太多，请稍后再试");
                user.setId(null);
            }
        }
    }

    private void kickOthers(Long userId, String keepToken) {
        for (String token : StpAppUtil.LOGIC.getTokenValueListByLoginId(userId)) {
            if (!token.equals(keepToken)) {
                StpAppUtil.LOGIC.logoutByTokenValue(token);
            }
        }
    }

    /** 当前请求所在的端（mini_app.id）；后台没添加过的小程序为 null */
    private Long currentAppId() {
        MiniApp app = miniApps.current();
        return app == null ? null : app.getId();
    }

    private void touchLogin(Long userId) {
        AppUser update = new AppUser();
        update.setId(userId);
        update.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(update);
    }

    /** 这个小程序里绑了该微信的账号 */
    private AppUser findByOpenid(MiniApp app, String openid) {
        UserWxBind b = bindMapper.selectOne(Wrappers.<UserWxBind>lambdaQuery()
                .eq(UserWxBind::getAppid, MiniApp.trim(app.getAppid())).eq(UserWxBind::getOpenid, openid));
        return b == null ? null : userMapper.selectById(b.getUserId());
    }

    private static String maskPhone(String phone) {
        return phone == null || phone.length() < 7 ? "" : phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private AppUser findByPhone(String phone) {
        return userMapper.selectOne(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getPhone, phone));
    }

    private static String defaultNickname(String phone) {
        return "考生" + phone.substring(phone.length() - 4);
    }
}
