package com.lemon.biz.user.login;

import com.lemon.biz.miniapp.entity.MiniApp;
import com.lemon.biz.miniapp.service.MiniAppService;
import com.lemon.biz.user.mapper.AppLoginLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 记录用户登录：端、方式、IP、设备。失败只记日志，不影响登录 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginLogService {

    /** 客户端上报设备信息的请求头 */
    public static final String DEVICE_HEADER = "X-Device";

    private final AppLoginLogMapper mapper;
    private final MiniAppService miniApps;

    public void record(Long userId, int method) {
        try {
            AppLoginLog l = new AppLoginLog();
            l.setUserId(userId);
            l.setMethod(method);
            MiniApp app = miniApps.current();
            l.setAppId(app == null ? null : app.getId());
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                HttpServletRequest req = attrs.getRequest();
                String ua = req.getHeader("User-Agent");
                DeviceInfo d = DeviceInfo.parse(ua, req.getHeader(DEVICE_HEADER));
                l.setIp(DeviceInfo.cut(req.getRemoteAddr(), 64));
                l.setPlatform(d.platform());
                l.setOs(d.os());
                l.setDevice(d.device());
                l.setClient(d.client());
                l.setUserAgent(DeviceInfo.cut(ua, 512));
            }
            mapper.insert(l);
        } catch (Exception e) {
            log.warn("记录登录失败 userId={}: {}", userId, e.getMessage());
        }
    }
}
