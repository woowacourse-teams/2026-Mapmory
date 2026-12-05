package com.mapmory.backend.common.handler;

import com.mapmory.backend.common.ProblemDetailFactory;
import com.mapmory.backend.common.exception.DbPoolTimeouts;
import com.mapmory.backend.common.http.RequestPaths;
import com.mapmory.backend.common.logging.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 다른 처리기가 받지 않은 예외를 500 {@code UNHANDLED_EXCEPTION}으로 응답하고 ERROR로 남긴다.
 *
 * <p>커넥션 풀 대기 초과(#792)만 예외다. 풀이 순간 바닥나면 상관없는 API까지 같은 Spring 예외로 실패하는데, 버그가 아니라
 * 잠깐 바쁜 것이고 다시 보내면 대개 성공한다. 그래서 503 {@code RETRY_LATER} + {@code Retry-After}로 응답하고
 * {@code event=DB_POOL_TIMEOUT} WARN으로 남긴다. 바깥 예외 타입이 여럿이라 타입별 처리기 대신 여기서 원인 체인으로 가린다.
 */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
public class UnexpectedExceptionHandler {

    static final String DB_POOL_TIMEOUT_DETAIL = "요청이 몰려 잠시 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.";

    private static final Logger log = LoggerFactory.getLogger(UnexpectedExceptionHandler.class);

    private final ProblemDetailFactory problemDetailFactory;

    public UnexpectedExceptionHandler(ProblemDetailFactory problemDetailFactory) {
        this.problemDetailFactory = problemDetailFactory;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handle(
            Exception exception,
            HttpServletRequest request
    ) {
        String uri = RequestPaths.patternOf(request);
        if (DbPoolTimeouts.isPoolTimeout(exception)) {
            log.atWarn()
                    .addKeyValue("event", "DB_POOL_TIMEOUT")
                    .addKeyValue("status", HttpStatus.SERVICE_UNAVAILABLE.value())
                    .addKeyValue("httpMethod", request.getMethod())
                    .addKeyValue("uri", uri)
                    .addKeyValue("requestId", MDC.get(RequestIdFilter.REQUEST_ID_MDC_KEY))
                    .addKeyValue("exception", exception.getClass().getSimpleName())
                    .setCause(exception)
                    .log("DB 커넥션 풀에서 커넥션을 얻지 못해 다시 시도하라고 응답했다");
            return RetryLaterResponses.of(problemDetailFactory, DB_POOL_TIMEOUT_DETAIL, request);
        }
        log.atError()
                .addKeyValue("event", "UNHANDLED_EXCEPTION")
                .addKeyValue("status", 500)
                .addKeyValue("httpMethod", request.getMethod())
                .addKeyValue("uri", uri)
                .setCause(exception)
                .log("Unhandled exception while processing {} {}",
                        request.getMethod(), uri);
        return problemDetailFactory.internalServerError(request);
    }
}
