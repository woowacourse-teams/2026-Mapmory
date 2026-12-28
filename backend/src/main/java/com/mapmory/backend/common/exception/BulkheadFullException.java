package com.mapmory.backend.common.exception;

import java.io.Serial;

/**
 * 같은 자원을 기다리는 요청이 이미 많아, 커넥션을 빌리기 전에 돌려보낸 요청. 503 {@code RETRY_LATER} + {@code Retry-After}다.
 *
 * <p>잠금을 기다리는 동안 커넥션을 쥐면 한 곳의 막힘이 풀 전체로 번진다(문서 24). 그래서 정해진 수만 들여보내고
 * 나머지는 메모리 줄에서 기다리다 시간이 지나면 이 예외로 끝낸다. 저장은 시작하지 않았으므로 다시 보내도 된다.
 */
public class BulkheadFullException extends BusinessException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String bulkhead;
    private final long waitedMillis;

    public BulkheadFullException(String bulkhead, long waitedMillis) {
        super(CommonErrorCode.RETRY_LATER, "요청이 몰려 잠시 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");
        this.bulkhead = bulkhead;
        this.waitedMillis = waitedMillis;
    }

    public String getBulkhead() {
        return bulkhead;
    }

    public long getWaitedMillis() {
        return waitedMillis;
    }
}
