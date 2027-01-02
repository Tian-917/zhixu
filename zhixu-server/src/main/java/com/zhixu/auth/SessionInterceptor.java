package com.zhixu.auth;

import java.util.regex.Pattern;

import com.zhixu.common.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class SessionInterceptor implements WebMvcConfigurer, HandlerInterceptor {
    public static final String SESSION = "zhixu.session";
    private static final Pattern BEARER = Pattern.compile("(?i:Bearer) ([A-Za-z0-9_-]{43})");
    private final SessionService sessions;

    public SessionInterceptor(SessionService sessions) {
        this.sessions = sessions;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/v1/**").excludePathPatterns(
                "/api/v1/auth/wechat", "/api/v1/deletion-receipts/{receiptId}");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var headers = request.getHeaders(HttpHeaders.AUTHORIZATION);
        if (!headers.hasMoreElements()) {
            throw ApiError.UNAUTHENTICATED.failure();
        }
        var bearer = BEARER.matcher(headers.nextElement());
        if (headers.hasMoreElements() || !bearer.matches()) {
            throw ApiError.UNAUTHENTICATED.failure();
        }
        request.setAttribute(SESSION, sessions.authenticate(bearer.group(1)));
        return true;
    }
}
