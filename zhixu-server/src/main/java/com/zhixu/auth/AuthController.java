package com.zhixu.auth;

import com.zhixu.common.web.ApiError;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
    private final WechatClient wechat;
    private final SessionService sessions;

    public AuthController(WechatClient wechat, SessionService sessions) {
        this.wechat = wechat;
        this.sessions = sessions;
    }

    @PostMapping("/auth/wechat")
    ResponseEntity<SessionService.LoginResult> login(@RequestBody JsonNode body) {
        var code = body.path("code");
        if (body.size() != 1 || !code.isString() || code.asString().isBlank() || code.asString().length() > 256) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        var openId = wechat.exchange(code.asString());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sessions.issue(openId));
    }

    @GetMapping("/me")
    SessionService.Me me(@RequestAttribute(SessionInterceptor.SESSION) SessionService.Session session) {
        return session.user();
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@RequestAttribute(SessionInterceptor.SESSION) SessionService.Session session) {
        sessions.logout(session);
    }
}
