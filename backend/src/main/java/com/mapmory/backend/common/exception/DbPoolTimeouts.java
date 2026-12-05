package com.mapmory.backend.common.exception;

import java.sql.SQLTransientConnectionException;

/**
 * DB 예외 가운데 커넥션 풀에서 커넥션을 얻지 못한 경우(풀 대기 초과)를 가려낸다. (#792)
 *
 * <p>HikariCP는 {@code connection-timeout} 안에 커넥션을 주지 못하면 {@link SQLTransientConnectionException}을 던진다.
 * Hibernate와 Spring이 이를 트랜잭션 시작에서는 {@code CannotCreateTransactionException}, 트랜잭션 안에서는
 * {@code DataAccessResourceFailureException}으로 감싸므로, 바깥 타입이 아니라 원인 체인으로 본다.
 * DB 연결이 끊긴 경우(드라이버의 {@code SQLNonTransientConnectionException}·{@code SQLRecoverableException})는 같은 바깥 타입으로
 * 오지만 기다려서 풀리는 일이 아니므로 여기에 넣지 않는다.
 */
public final class DbPoolTimeouts {

    private DbPoolTimeouts() {
    }

    public static boolean isPoolTimeout(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLTransientConnectionException) {
                return true;
            }
            if (cause.getCause() == cause) {
                return false;
            }
        }
        return false;
    }
}
