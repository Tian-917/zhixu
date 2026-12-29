package com.zhixu.auth;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.zhixu.common.web.ApiError;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
public final class WechatClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
    private final String appId;
    private final String secret;
    private final URI endpoint;
    private final Duration timeout;

    public WechatClient() {
        this(System.getenv("ZHIXU_WECHAT_APP_ID"), System.getenv("ZHIXU_WECHAT_APP_SECRET"),
                URI.create("https://api.weixin.qq.com/sns/jscode2session"), Duration.ofSeconds(5));
    }

    WechatClient(String appId, String secret, URI endpoint, Duration timeout) {
        this.appId = appId;
        this.secret = secret;
        this.endpoint = endpoint;
        this.timeout = timeout;
    }

    String appId() {
        return appId;
    }

    String exchange(String code) {
        if (appId == null || appId.isBlank() || secret == null || secret.isBlank()) {
            throw ApiError.WECHAT_UNAVAILABLE.failure();
        }
        var uri = URI.create(endpoint + "?appid=" + encode(appId) + "&secret=" + encode(secret)
                + "&js_code=" + encode(code) + "&grant_type=authorization_code");
        var request = HttpRequest.newBuilder(uri).timeout(timeout).GET().build();
        // Bound the entire exchange, including a stalled body. Never log the URI or upstream errors.
        var pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != 200) {
                throw ApiError.WECHAT_UNAVAILABLE.failure();
            }
            var result = JSON.readTree(response.body());
            if (result == null || !result.isObject()) {
                throw ApiError.WECHAT_UNAVAILABLE.failure();
            }
            var error = result.get("errcode");
            if (error != null) {
                if (!error.isInt()) {
                    throw ApiError.WECHAT_UNAVAILABLE.failure();
                }
                switch (error.intValue()) {
                    case 0 -> { }
                    case 40029, 40163, 40226 -> throw ApiError.UNAUTHENTICATED.failure();
                    case 45011 -> throw ApiError.RATE_LIMITED.failure();
                    default -> throw ApiError.WECHAT_UNAVAILABLE.failure();
                }
            }
            var openId = result.path("openid");
            var key = result.path("session_key");
            if (!openId.isString() || openId.asString().isBlank() || openId.asString().length() > 128
                    || !key.isString() || key.asString().isBlank()) {
                throw ApiError.WECHAT_UNAVAILABLE.failure();
            }
            return openId.asString();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw ApiError.WECHAT_UNAVAILABLE.failure();
        } catch (ExecutionException | TimeoutException | JacksonException failure) {
            throw ApiError.WECHAT_UNAVAILABLE.failure();
        } finally {
            pending.cancel(true);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
