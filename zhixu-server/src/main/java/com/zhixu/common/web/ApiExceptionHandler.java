package com.zhixu.common.web;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import com.zhixu.common.SafeLog;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    public record Body(String code, String message, UUID requestId,
                       @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ApiError.Detail> details) {}

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Body> handle(Exception exception, HttpServletRequest request) {
        ApiError error = translate(exception);
        if (error == ApiError.INTERNAL_ERROR) {
            SafeLog.unexpected(exception);
        }
        var response = ResponseEntity.status(error.status).contentType(MediaType.APPLICATION_JSON);
        if (error == ApiError.METHOD_NOT_ALLOWED && exception instanceof ErrorResponse web) {
            response.headers(headers -> headers.setAllow(web.getHeaders().getAllow()));
        }
        return response.body(new Body(error.name(), error.message, RequestTraceFilter.requestId(request),
                exception instanceof ApiError.Failure failure ? failure.details : List.of()));
    }

    private ApiError translate(Exception exception) {
        if (exception instanceof ApiError.Failure failure) {
            return failure.error();
        }
        if (exception instanceof org.springframework.web.multipart.MaxUploadSizeExceededException) {
            return ApiError.FILE_TOO_LARGE;
        }
        if (exception instanceof org.springframework.web.multipart.MultipartException) {
            return ApiError.INVALID_FILE;
        }
        if (exception instanceof MissingRequestHeaderException missing
                && "If-Match".equalsIgnoreCase(missing.getHeaderName())) {
            return ApiError.VERSION_REQUIRED;
        }
        if (exception instanceof BindException || exception instanceof TypeMismatchException
                || exception instanceof HttpMessageNotReadableException
                || exception instanceof ConstraintViolationException) {
            return ApiError.VALIDATION_ERROR;
        }
        if (exception instanceof ErrorResponse web) {
            return switch (web.getStatusCode().value()) {
                case 400 -> ApiError.VALIDATION_ERROR;
                case 401 -> ApiError.UNAUTHENTICATED;
                case 404 -> ApiError.NOT_FOUND;
                case 405 -> ApiError.METHOD_NOT_ALLOWED;
                case 406 -> ApiError.NOT_ACCEPTABLE;
                case 413 -> ApiError.PAYLOAD_TOO_LARGE;
                case 415 -> ApiError.UNSUPPORTED_MEDIA;
                case 422 -> ApiError.INVALID_CONTENT;
                case 429 -> ApiError.RATE_LIMITED;
                default -> ApiError.INTERNAL_ERROR;
            };
        }
        return ApiError.INTERNAL_ERROR;
    }
}
