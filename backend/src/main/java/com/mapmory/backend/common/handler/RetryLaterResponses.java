package com.mapmory.backend.common.handler;

import com.mapmory.backend.common.ProblemDetailFactory;
import com.mapmory.backend.common.exception.CommonErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

/**
 * 잠시 뒤 같은 요청을 다시 보내면 되는 실패를 503 {@code RETRY_LATER} + {@code Retry-After}로 응답한다.
 * 잠금 충돌(#753)과 커넥션 풀 대기 초과(#792)가 같은 응답 모양을 쓰고, 원인에 따라 {@code detail}만 다르다.
 */
final class RetryLaterResponses {

    static final int RETRY_AFTER_SECONDS = 1;

    private RetryLaterResponses() {
    }

    static ResponseEntity<ProblemDetail> of(
            ProblemDetailFactory problemDetailFactory,
            String detail,
            HttpServletRequest request
    ) {
        ResponseEntity<ProblemDetail> response = problemDetailFactory.from(
                HttpStatus.SERVICE_UNAVAILABLE, CommonErrorCode.RETRY_LATER, detail, request);
        ProblemDetail problem = response.getBody();
        problem.setProperty("retryAfterSeconds", RETRY_AFTER_SECONDS);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .headers(response.getHeaders())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(RETRY_AFTER_SECONDS))
                .body(problem);
    }
}
