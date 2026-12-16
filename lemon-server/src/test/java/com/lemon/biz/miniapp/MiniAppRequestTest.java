package com.lemon.biz.miniapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lemon.biz.miniapp.service.MiniAppService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class MiniAppRequestTest {

    private static MockHttpServletRequest req(String header, String referer) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", "/api/app/home");
        if (header != null) {
            r.addHeader(MiniAppService.HEADER, header);
        }
        if (referer != null) {
            r.addHeader("Referer", referer);
        }
        return r;
    }

    @Test
    void headerFirst() {
        assertEquals("wx13d9372f0e91a86d", MiniAppService.requestAppid(
                req("wx13d9372f0e91a86d", "https://servicewechat.com/wxaaaaaaaaaaaaaaaa/3/page-frame.html")));
    }

    @Test
    void refererForOldVersions() {
        assertEquals("wxaaaaaaaaaaaaaaaa", MiniAppService.requestAppid(
                req(null, "https://servicewechat.com/wxaaaaaaaaaaaaaaaa/devtools/page-frame.html")));
        assertEquals("wxaaaaaaaaaaaaaaaa", MiniAppService.requestAppid(
                req("not-an-appid", "https://servicewechat.com/wxaaaaaaaaaaaaaaaa/0/page-frame.html")));
    }

    @Test
    void webHasNoAppid() {
        assertNull(MiniAppService.requestAppid(req(null, "https://app.example.com/pages/index/index")));
        assertNull(MiniAppService.requestAppid(req(null, null)));
        // 伪造成 servicewechat 子路径以外的不认
        assertNull(MiniAppService.requestAppid(req(null, "https://evil.com/?https://servicewechat.com/wxaaaaaaaaaaaaaaaa/1/")));
    }
}
