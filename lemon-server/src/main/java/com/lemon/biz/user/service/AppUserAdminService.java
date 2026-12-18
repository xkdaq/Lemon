package com.lemon.biz.user.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lemon.biz.user.entity.AppUser;
import com.lemon.biz.user.mapper.AppUserMapper;
import com.lemon.common.BizException;
import com.lemon.common.PageQuery;
import com.lemon.common.PageResult;
import com.lemon.common.Status;
import com.lemon.security.StpAdminUtil;
import com.lemon.security.StpAppUtil;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 管理端：用户端用户列表、禁用、改密码、查看完整手机号。详情见 {@link AppUserDetailService}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppUserAdminService {

    private final AppUserMapper mapper;
    private final PasswordEncoder passwordEncoder;

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class UserQuery extends PageQuery {
        /** 匹配手机号、用户名、昵称或用户 ID */
        private String keyword;
        private Integer status;
        /** 注册来源：mini_app.id；0 = 不知道（老系统导入等） */
        private Long registerAppId;
    }

    public PageResult<AppUser> page(UserQuery q) {
        return PageResult.of(mapper.selectPage(q.toPage(), Wrappers.<AppUser>lambdaQuery()
                .and(StringUtils.hasText(q.getKeyword()), w -> {
                    String kw = q.getKeyword().trim();
                    w.like(AppUser::getPhone, kw).or().like(AppUser::getNickname, kw).or().like(AppUser::getUsername, kw);
                    if (kw.matches("\\d{1,10}")) {
                        w.or().eq(AppUser::getId, Long.parseLong(kw));
                    }
                })
                .eq(q.getStatus() != null, AppUser::getStatus, q.getStatus())
                .eq(q.getRegisterAppId() != null && q.getRegisterAppId() > 0, AppUser::getRegisterAppId, q.getRegisterAppId())
                .isNull(q.getRegisterAppId() != null && q.getRegisterAppId() == 0, AppUser::getRegisterAppId)
                .orderByDesc(AppUser::getId)));
    }

    /**
     * 管理员给用户设密码：原密码立即失效、所有设备下线。mustChange = 用户用这个密码登录后要求改密码
     * （发给用户的临时密码建议勾上）。
     */
    public void setPassword(Long id, String password, boolean mustChange) {
        BizException.notNull(mapper.selectById(id), "用户不存在");
        mapper.update(null, Wrappers.<AppUser>lambdaUpdate()
                .set(AppUser::getPassword, passwordEncoder.encode(password))
                .set(AppUser::getMustChangePassword, mustChange ? 1 : 0)
                .eq(AppUser::getId, id));
        StpAppUtil.LOGIC.logout(id);
        log.info("管理员 {} 修改了用户 {} 的密码（要求改密：{}）", StpAdminUtil.adminId(), id, mustChange);
    }

    /** 完整手机号（后台列表、详情里都是脱敏的）。每次查看都记日志 */
    public String fullPhone(Long id) {
        AppUser user = BizException.notNull(mapper.selectById(id), "用户不存在");
        log.info("管理员 {} 查看了用户 {} 的完整手机号", StpAdminUtil.adminId(), id);
        return user.getPhone();
    }

    public void updateStatus(Long id, int status) {
        AppUser user = BizException.notNull(mapper.selectById(id), "用户不存在");
        user.setStatus(status);
        mapper.updateById(user);
        if (status != Status.ON) {
            // 禁用后立即下线
            StpAppUtil.LOGIC.logout(id);
        }
    }
}
