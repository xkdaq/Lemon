package com.lemon.biz.user.wx;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * 微信接口拒绝分块传输的请求（HTTP 412），发给微信的 POST 必须带 Content-Length。
 * 2026-11-30 线上获取 access_token 就是因为把 Map 直接交给 RestClient、走了分块传输而失败。
 */
class WxPostJsonTest {

    private HttpServer server;
    private final AtomicReference<String> contentLength = new AtomicReference<>();
    private final AtomicReference<String> transferEncoding = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            contentLength.set(ex.getRequestHeaders().getFirst("Content-Length"));
            transferEncoding.set(ex.getRequestHeaders().getFirst("Transfer-Encoding"));
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "{\"errcode\":0}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/cgi-bin/stable_token?x=1";
    }

    @Test
    void mapBodyIsSentWithContentLength() {
        String resp = WxMiniClient.postJson(RestClient.create(), url(), Map.of("grant_type", "client_credential"));
        assertThat(resp).isEqualTo("{\"errcode\":0}");
        assertThat(transferEncoding.get()).isNull();
        assertThat(contentLength.get()).isEqualTo(String.valueOf(body.get().getBytes(StandardCharsets.UTF_8).length));
        assertThat(body.get()).isEqualTo("{\"grant_type\":\"client_credential\"}");
    }

    @Test
    void stringBodyIsSentByteForByte() {
        // 虚拟支付签名基于原始字符串，发出去的必须一模一样（含中文、空格、键顺序）
        String payload = "{\"openid\": \"o1\", \"env\": 0, \"biz_meta\": \"中文\"}";
        WxMiniClient.postJson(RestClient.create(), url(), payload);
        assertThat(body.get()).isEqualTo(payload);
        assertThat(transferEncoding.get()).isNull();
        assertThat(contentLength.get()).isEqualTo(String.valueOf(payload.getBytes(StandardCharsets.UTF_8).length));
    }
}
