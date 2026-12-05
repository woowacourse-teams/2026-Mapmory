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
 *
 * <p>HikariCP는 DB가 죽어 새 커넥션을 만들지 못할 때도 대기 초과로 {@link SQLTransientConnectionException}을 던지고, 마지막으로
 * 커넥션을 만들다 실패한 원인을 cause에 담는다(커넥션 만들기에 성공하면 그 원인은 비워진다). 그래서 cause가 없을 때만
 * "요청이 몰려 풀이 잠깐 바닥남"으로 보고, cause가 있으면 DB 장애로 보아 넣지 않는다. (#793 리뷰)
 * 커넥션 만들기가 한 번 실패한 직후 아직 다시 만들지 못한 사이에 몰림이 겹치면 DB 장애로 잘못 볼 수 있지만, 장애를 놓치는 쪽보다
 * 알람이 한 번 더 울리는 쪽을 택한다.
 */
public final class DbPoolTimeouts {

    private DbPoolTimeouts() {
    }

    public static boolean isPoolTimeout(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLTransientConnectionException) {
                return cause.getCause() == null;
            }
            if (cause.getCause() == cause) {
                return false;
            }
        }
        return false;
    }
}
