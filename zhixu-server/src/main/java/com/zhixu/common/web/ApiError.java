package com.zhixu.common.web;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

public enum ApiError {
    VALIDATION_ERROR(400, "请检查请求参数"),
    INVALID_CURSOR(400, "分页游标无效，请从第一页刷新"),
    UNAUTHENTICATED(401, "请重新登录"),
    NO_CURRENT_SEMESTER(404, "请先设置当前学期"),
    STATE_CONFLICT(409, "已归档，请先恢复学期或课程"),
    DRAFT_CONFIRMED(409, "草稿已确认，请到题库查看试卷"),
    ANSWER_VERSION_CONFLICT(409, "该题已有较新的答案，请先同步"),
    UNANSWERED_CONFIRMATION_REQUIRED(409, "仍有未答题，请确认是否交卷"),
    NOT_SUBMITTED(409, "本次练习尚未交卷"),
    NOT_SELF_GRADABLE(409, "此题不能自评"),
    EXAM_OVERLAP(409, "考试时间重叠，请核对后再保存"),
    SCHEDULE_IN_USE(409, "已有排课使用这些周次或节次，请先调整排课"),
    OUTSIDE_TEACHING_WEEKS(422, "所选日期不在本学期教学周内"),
    INVALID_SLOT(422, "请检查节次范围、时间顺序与重叠"),
    INVALID_WEEK(422, "请检查学期周数、周次范围与单双周是否匹配"),
    INVALID_MONDAY(422, "第 1 周起始日必须是周一"),
    NOT_FOUND(404, "未找到资源"),
    METHOD_NOT_ALLOWED(405, "不支持该请求方法"),
    NOT_ACCEPTABLE(406, "不支持该响应格式"),
    IDEMPOTENCY_CONFLICT(409, "操作标识已用于其他参数"),
    RESOURCE_GONE(410, "资源已清理"),
    VERSION_CONFLICT(412, "数据已更新，请刷新后重试"),
    PAYLOAD_TOO_LARGE(413, "请求内容过大"),
    UNSUPPORTED_MEDIA(415, "不支持该内容类型"),
    FILE_TOO_LARGE(413, "每份文件不能超过 5 MiB"),
    FILE_TYPE(415, "仅支持 PDF 或 DOCX，请检查文件后缀和实际格式是否一致"),
    INVALID_FILE(422, "文件为空、已损坏或结构不完整，请重新导出"),
    ENCRYPTED_FILE(422, "暂不支持加密文件，请先解除密码保护"),
    STRUCTURE_LIMIT(422, "PDF 最多 30 页，DOCX 解压后最多 20 MiB，请拆分复杂文件"),
    PARSE_CONFLICT(409, "当前任务无法重试或取消，请刷新状态"),
    UPLOAD_BUSY(409, "文件正在上传或校验，请稍后刷新"),
    UPLOAD_QUOTA(429, "每人限一份在途文件，24 小时最多上传 20 次，请先清理或稍后再试"),
    STORAGE_UNAVAILABLE(503, "私有存储暂不可用，请稍后重选或使用文本导入"),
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

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Detail(String field, String reason, String resourceId) {}

    public Failure failure() {
        return failure(List.of());
    }

    public Failure failure(List<Detail> details) {
        return new Failure(this, details);
    }

    public static final class Failure extends RuntimeException {
        private final ApiError error;

        final transient List<Detail> details;

        private Failure(ApiError error, List<Detail> details) {
            super(error.name());
            this.error = error;
            this.details = List.copyOf(details);
        }

        public ApiError error() {
            return error;
        }
    }
}
