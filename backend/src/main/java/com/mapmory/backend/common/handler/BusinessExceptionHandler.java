package com.mapmory.backend.common.handler;

import com.mapmory.backend.common.ProblemDetailFactory;
import com.mapmory.backend.common.http.RequestPaths;
import com.mapmory.backend.common.exception.BulkheadFullException;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.exception.ErrorCode;
import com.mapmory.backend.common.exception.ErrorKind;
import com.mapmory.backend.common.exception.RateLimitedException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class BusinessExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(BusinessExceptionHandler.class);

    private final ProblemDetailFactory problemDetailFactory;

    public BusinessExceptionHandler(ProblemDetailFactory problemDetailFactory) {
        this.problemDetailFactory = problemDetailFactory;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ProblemDetail> handle(
            BusinessException exception,
            HttpServletRequest request
    ) {
        HttpStatus status = toHttpStatus(exception.getErrorCode().kind());

        log(exception, status, request);

        return problemDetailFactory.from(
                status,
                exception.getErrorCode(),
                exception.getDetail(),
                request
        );
    }

    /**
     * 벌크헤드 줄에서 시간이 지나 커넥션을 빌리기 전에 돌려보낸 요청. 다른 RETRY_LATER(잠금 충돌, 풀 대기 초과)와 같은 응답 모양이다.
     * 몰림의 신호라 WARN으로 남긴다. 어느 줄에서 얼마나 기다렸는지 남겨 그룹 몰림과 장애를 구분한다.
     */
    @ExceptionHandler(BulkheadFullException.class)
    public ResponseEntity<ProblemDetail> handle(
            BulkheadFullException exception,
            HttpServletRequest request
    ) {
        String uri = RequestPaths.patternOf(request);
        log.atWarn()
                .addKeyValue("event", "BULKHEAD_FULL")
                .addKeyValue("bulkhead", exception.getBulkhead())
                .addKeyValue("waitedMs", exception.getWaitedMillis())
                .addKeyValue("httpMethod", request.getMethod())
                .addKeyValue("uri", uri)
                .log("Bulkhead full: bulkhead={}, waitedMs={}, method={}, uri={}",
                        exception.getBulkhead(), exception.getWaitedMillis(), request.getMethod(), uri);
        return RetryLaterResponses.of(problemDetailFactory, exception.getDetail(), request);
    }

    @ExceptionHandler(RateLimitedException.class)
    public ResponseEntity<ProblemDetail> handle(
            RateLimitedException exception,
            HttpServletRequest request
    ) {
        ResponseEntity<ProblemDetail> response = handle((BusinessException) exception, request);
        response.getBody().setProperty("retryAfterSeconds", exception.getRetryAfterSeconds());
        return response;
    }

    private static void log(
            BusinessException exception,
            HttpStatus status,
            HttpServletRequest request
    ) {
        ErrorCode errorCode = exception.getErrorCode();
        String uri = RequestPaths.patternOf(request);
        LoggingEventBuilder event = log.atLevel(errorCode.logLevel());

        event.addKeyValue("event", "BUSINESS_EXCEPTION")
                .addKeyValue("errorCode", errorCode.code())
                .addKeyValue("status", status.value())
                .addKeyValue("httpMethod", request.getMethod())
                .addKeyValue("uri", uri);
        if (errorCode.kind() == ErrorKind.SERVICE_UNAVAILABLE) {
            event.setCause(exception);
        }

        event.log("Business exception: code={}, status={}, method={}, uri={}",
                errorCode.code(),
                status.value(),
                request.getMethod(),
                uri);
    }

    private static HttpStatus toHttpStatus(ErrorKind kind) {
        return switch (kind) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case AUTHENTICATION_REQUIRED -> HttpStatus.UNAUTHORIZED;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case TOO_MANY_REQUESTS -> HttpStatus.TOO_MANY_REQUESTS;
            case SERVICE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }
}
