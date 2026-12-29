package com.zhixu.common.web;

public enum ApiError {
    VALIDATION_ERROR(400, "请检查请求参数"),
    INVALID_CURSOR(400, "分页游标无效，请从第一页刷新"),
    UNAUTHENTICATED(401, "请重新登录"),
    NOT_FOUND(404, "未找到资源"),
    METHOD_NOT_ALLOWED(405, "不支持该请求方法"),
    NOT_ACCEPTABLE(406, "不支持该响应格式"),
    IDEMPOTENCY_CONFLICT(409, "操作标识已用于其他参数"),
    RESOURCE_GONE(410, "资源已清理"),
    VERSION_CONFLICT(412, "数据已更新，请刷新后重试"),
    PAYLOAD_TOO_LARGE(413, "请求内容过大"),
    UNSUPPORTED_MEDIA(415, "不支持该内容类型"),
    INVALID_CONTENT(422, "内容无法处理"),
    VERSION_REQUIRED(428, "请提供资源版本"),
    RATE_LIMITED(429, "操作频繁，请稍后再试"),
    INTERNAL_ERROR(500, "服务暂时不可用，请稍后再试"),
    WECHAT_UNAVAILABLE(503, "微信登录暂时不可用，请稍后再试");

    final int status;
    final String message;

    ApiError(int status, String message) {
        this.status = status;
        this.message = message;
    }

    public Failure failure() {
        return new Failure(this);
    }

    public static final class Failure extends RuntimeException {
        private final ApiError error;

        private Failure(ApiError error) {
            super(error.name());
            this.error = error;
        }

        public ApiError error() {
            return error;
        }
    }
}
