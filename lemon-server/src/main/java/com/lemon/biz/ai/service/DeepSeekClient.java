package com.lemon.biz.ai.service;

import com.lemon.common.JsonUtil;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * DeepSeek 对话接口（OpenAI 兼容），流式返回。
 * <p>
 * 文档：https://api-docs.deepseek.com/zh-cn/api/create-chat-completion 。
 * 关闭思考模式（thinking.type = disabled）：讲解选择题不需要推理过程，更快也更便宜。
 * 流式时 usage 在 [DONE] 前最后一个 chunk 里（stream_options.include_usage）。
 */
@Slf4j
@Component
public class DeepSeekClient {

    /** 一次生成最长等多久（从发出请求到收完） */
    private static final Duration TOTAL_TIMEOUT = Duration.ofSeconds(120);

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "deepseek-watchdog");
        t.setDaemon(true);
        return t;
    });

    private final String baseUrl;

    public DeepSeekClient(@Value("${lemon.ai.base-url:https://api.deepseek.com}") String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /** 用量：输入（缓存命中 / 未命中）、输出 tokens */
    public record Usage(int hit, int miss, int output) {
        public static final Usage NONE = new Usage(0, 0, 0);
    }

    public record Result(String content, Usage usage) {
    }

    /** 调用失败；message 是给管理员看的原因，usage 是失败前已经产生的用量（一般为 0） */
    public static class AiException extends RuntimeException {
        private final transient Usage usage;

        public AiException(String message, Usage usage) {
            super(message);
            this.usage = usage == null ? Usage.NONE : usage;
        }

        public Usage usage() {
            return usage;
        }
    }

    /**
     * 流式对话。
     *
     * @param onText 每收到一段文字回调一次，参数是到目前为止的全文（同一线程里调用）
     */
    public Result chat(String apiKey, String model, String system, String user, int maxTokens, Consumer<String> onText) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user)));
        body.put("stream", true);
        body.put("stream_options", Map.of("include_usage", true));
        body.put("thinking", Map.of("type", "disabled"));
        body.put("temperature", 0.6);
        body.put("max_tokens", maxTokens);
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                // 只管到收到响应头为止；收内容的总时长由下面的 watchdog 控制
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(JsonUtil.toJson(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<Stream<String>> resp;
        try {
            resp = HTTP.send(req, HttpResponse.BodyHandlers.ofLines());
        } catch (java.net.http.HttpTimeoutException e) {
            throw new AiException("DeepSeek 响应超时", null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("请求被中断", null);
        } catch (Exception e) {
            throw new AiException("连接 DeepSeek 失败：" + e.getMessage(), null);
        }

        try (Stream<String> lines = resp.body()) {
            if (resp.statusCode() != 200) {
                String err = lines.limit(50).collect(Collectors.joining("\n"));
                throw new AiException(httpError(resp.statusCode(), err), null);
            }
            // 超过总时长就关掉流，下面的读取会结束
            ScheduledFuture<?> guard = WATCHDOG.schedule(lines::close, TOTAL_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            StringBuilder text = new StringBuilder();
            Usage usage = Usage.NONE;
            String finish = null;
            boolean done = false;
            try {
                Iterator<String> it = lines.iterator();
                while (it.hasNext()) {
                    String line = it.next();
                    // SSE：只看 data 行（": keep-alive" 之类的注释行跳过）
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).strip();
                    if ("[DONE]".equals(data)) {
                        done = true;
                        break;
                    }
                    JsonNode node = JsonUtil.readTree(data);
                    JsonNode u = node.get("usage");
                    if (u != null && !u.isNull()) {
                        usage = new Usage(u.path("prompt_cache_hit_tokens").asInt(0),
                                u.path("prompt_cache_miss_tokens").asInt(0), u.path("completion_tokens").asInt(0));
                    }
                    JsonNode choice = node.path("choices").path(0);
                    String piece = choice.path("delta").path("content").asString("");
                    if (!piece.isEmpty()) {
                        text.append(piece);
                        onText.accept(text.toString());
                    }
                    String f = choice.path("finish_reason").asString("");
                    if (!f.isEmpty()) {
                        finish = f;
                    }
                }
            } catch (RuntimeException e) {
                if (e instanceof AiException) {
                    throw e;
                }
                throw new AiException(guard.isDone() ? "生成超时" : "读取返回内容失败：" + e.getMessage(), usage);
            } finally {
                guard.cancel(false);
            }
            if (!done && finish == null) {
                throw new AiException(guard.isDone() ? "生成超时" : "返回内容不完整", usage);
            }
            if ("content_filter".equals(finish)) {
                throw new AiException("内容被 DeepSeek 过滤", usage);
            }
            return new Result(text.toString(), usage);
        }
    }

    /** 把 DeepSeek 的错误码翻译成管理员看得懂的话 */
    private static String httpError(int status, String body) {
        String msg = "";
        try {
            msg = JsonUtil.readTree(body).path("error").path("message").asString("");
        } catch (Exception ignored) {
            // 不是 JSON
        }
        String reason = switch (status) {
            case 400, 422 -> "请求参数错误（检查模型名）";
            case 401 -> "API Key 无效";
            case 402 -> "DeepSeek 账户余额不足";
            case 429 -> "请求太频繁";
            case 500, 503 -> "DeepSeek 服务繁忙";
            default -> "HTTP " + status;
        };
        log.warn("DeepSeek 调用失败: {} {}", status, body.length() > 300 ? body.substring(0, 300) : body);
        return msg.isBlank() ? reason : reason + "：" + (msg.length() > 120 ? msg.substring(0, 120) : msg);
    }
}
