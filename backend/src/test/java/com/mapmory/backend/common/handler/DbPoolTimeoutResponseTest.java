package com.mapmory.backend.common.handler;

import static com.mapmory.backend.support.LogEvents.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.mapmory.backend.common.ProblemDetailFactory;
import com.mapmory.backend.common.logging.RequestIdFilter;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientConnectionException;
import org.hibernate.exception.JDBCConnectionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 커넥션 풀에서 커넥션을 얻지 못한 요청(풀 대기 초과)을 500 대신 503으로 응답하는지 본다. (#792)
 *
 * <p>예외는 운영에서 오는 모양대로 만든다. HikariCP가 {@link SQLTransientConnectionException}을 던지고, Hibernate가
 * {@link JDBCConnectionException}으로 감싸고, Spring이 다시 감싼다. 트랜잭션을 시작하다 실패하면
 * {@link CannotCreateTransactionException}, 트랜잭션 안에서 처음 커넥션을 얻다 실패하면
 * {@link DataAccessResourceFailureException}이다.
 *
 * <p>운영과 같이 모든 예외를 받는 {@link UnexpectedExceptionHandler}와 잠금 충돌 처리기를 함께 등록하고,
 * 로그는 처리기 패키지의 로거에서 받아 어느 처리기가 남기든 같은 기준으로 본다.
 */
class DbPoolTimeoutResponseTest {

    private static final String REQUEST_ID = "req-db-pool-timeout";
    private static final String HIKARI_TIMEOUT_MESSAGE =
            "HikariPool-1 - Connection is not available, request timed out after 500ms "
                    + "(total=10, active=10, idle=0, waiting=12)";

    private final Logger handlerLogger = (Logger) LoggerFactory.getLogger("com.mapmory.backend.common.handler");
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ProblemDetailFactory problemDetailFactory = new ProblemDetailFactory();
        mockMvc = MockMvcBuilders.standaloneSetup(new PoolTimeoutController())
                .setControllerAdvice(
                        new UnexpectedExceptionHandler(problemDetailFactory),
                        new LockConflictExceptionHandler(problemDetailFactory))
                .build();
        logs.start();
        handlerLogger.addAppender(logs);
        MDC.put(RequestIdFilter.REQUEST_ID_MDC_KEY, REQUEST_ID);
    }

    @AfterEach
    void tearDown() {
        handlerLogger.detachAppender(logs);
        MDC.remove(RequestIdFilter.REQUEST_ID_MDC_KEY);
    }

    @Test
    @DisplayName("트랜잭션을 시작하다 풀 대기 초과로 실패하면 503 RETRY_LATER와 Retry-After 1초로 응답한다")
    void 트랜잭션_시작에서_풀_대기_초과면_503() throws Exception {
        mockMvc.perform(get("/test/pool-timeout/begin"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"))
                .andExpect(jsonPath("$.code").value("RETRY_LATER"))
                .andExpect(jsonPath("$.retryAfterSeconds").value(1));
    }

    @Test
    @DisplayName("트랜잭션 안에서 커넥션을 얻다 풀 대기 초과로 실패해도 503 RETRY_LATER와 Retry-After 1초로 응답한다")
    void 쿼리_중_풀_대기_초과도_503() throws Exception {
        mockMvc.perform(get("/test/pool-timeout/query"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"))
                .andExpect(jsonPath("$.code").value("RETRY_LATER"))
                .andExpect(jsonPath("$.retryAfterSeconds").value(1));
    }

    // RETRY_LATER의 기본 문구는 잠금 충돌("같은 데이터를 바꾸는 요청이 겹쳐")이라, 풀 대기 초과에는 맞지 않는다.
    @Test
    @DisplayName("풀 대기 초과 응답의 detail은 잠금 충돌 문구가 아니라 요청이 몰렸다는 일반 문구다")
    void 풀_대기_초과의_detail은_일반_문구() throws Exception {
        mockMvc.perform(get("/test/pool-timeout/begin"))
                .andExpect(jsonPath("$.detail").value("요청이 몰려 잠시 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."));
    }

    @Test
    @DisplayName("풀 대기 초과는 DB_POOL_TIMEOUT WARN 로그를 requestId·method·uri·status와 함께 한 번 남기고 UNHANDLED_EXCEPTION은 남기지 않는다")
    void 풀_대기_초과는_WARN_한_번() throws Exception {
        mockMvc.perform(get("/test/pool-timeout/members/{memberId}", 817L))
                .andExpect(status().isServiceUnavailable());

        assertThat(logs.list)
                .extracting(event -> field(event, "event") + ":" + event.getLevel())
                .containsExactly("DB_POOL_TIMEOUT:" + Level.WARN);
        ILoggingEvent event = logs.list.getFirst();
        // requestId는 MDC에서 구조화 로그로 들어간다. key-value로 또 넣으면 로그 줄이 버려진다(#796).
        assertThat(event.getMDCPropertyMap()).containsEntry(RequestIdFilter.REQUEST_ID_MDC_KEY, REQUEST_ID);
        assertThat(field(event, "httpMethod")).isEqualTo("GET");
        assertThat(field(event, "uri")).isEqualTo("/test/pool-timeout/members/{memberId}");
        assertThat(field(event, "status")).isEqualTo(503);
    }

    // DB 연결이 끊긴 경우(MySQL 드라이버 Communications link failure)도 같은 Spring 예외로 온다. 이건 기다려서 풀리는
    // 일이 아니므로 지금처럼 500이고 ERROR로 남아 알람이 가야 한다.
    @Test
    @DisplayName("같은 종류의 예외라도 원인이 풀 대기 초과가 아니면 지금처럼 500 UNHANDLED_EXCEPTION이다")
    void 풀_대기_초과가_아니면_500() throws Exception {
        mockMvc.perform(get("/test/connection-lost"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));

        assertThat(logs.list)
                .extracting(event -> field(event, "event") + ":" + event.getLevel())
                .containsExactly("UNHANDLED_EXCEPTION:" + Level.ERROR);
    }

    // HikariCP는 DB가 죽어 새 커넥션을 만들지 못할 때도 같은 SQLTransientConnectionException을 던지고, 마지막으로 커넥션을
    // 만들다 실패한 원인(드라이버의 연결 오류)을 cause에 담는다. 이건 몰려서가 아니라 DB 장애라 기다려도 풀리지 않으므로
    // 지금처럼 500이고 ERROR로 남아 알람이 가야 한다. (#793 리뷰)
    @Test
    @DisplayName("풀 대기 초과에 DB 연결 실패가 원인으로 담겨 있으면(DB 장애) 503이 아니라 지금처럼 500 UNHANDLED_EXCEPTION이다")
    void DB_장애로_인한_풀_대기_초과는_500() throws Exception {
        mockMvc.perform(get("/test/pool-timeout/db-down"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));

        assertThat(logs.list)
                .extracting(event -> field(event, "event") + ":" + event.getLevel())
                .containsExactly("UNHANDLED_EXCEPTION:" + Level.ERROR);
    }

    @RestController
    private static class PoolTimeoutController {

        @GetMapping("/test/pool-timeout/begin")
        void begin() {
            throw new CannotCreateTransactionException("Could not open JPA EntityManager for transaction",
                    hibernateConnectionFailure(new SQLTransientConnectionException(HIKARI_TIMEOUT_MESSAGE)));
        }

        @GetMapping("/test/pool-timeout/query")
        void query() {
            throw new DataAccessResourceFailureException("Unable to acquire JDBC Connection",
                    hibernateConnectionFailure(new SQLTransientConnectionException(HIKARI_TIMEOUT_MESSAGE)));
        }

        @GetMapping("/test/pool-timeout/members/{memberId}")
        void member(@PathVariable Long memberId) {
            begin();
        }

        // HikariPool.createTimeoutException과 같은 모양: 대기 초과 예외의 cause에 마지막 커넥션 생성 실패를 담는다.
        @GetMapping("/test/pool-timeout/db-down")
        void dbDown() {
            SQLRecoverableException lastConnectionFailure =
                    new SQLRecoverableException("Communications link failure", "08S01");
            SQLTransientConnectionException timeout = new SQLTransientConnectionException(
                    HIKARI_TIMEOUT_MESSAGE, "08S01", 0, lastConnectionFailure);
            timeout.setNextException(lastConnectionFailure);
            throw new CannotCreateTransactionException("Could not open JPA EntityManager for transaction",
                    hibernateConnectionFailure(timeout));
        }

        @GetMapping("/test/connection-lost")
        void connectionLost() {
            throw new DataAccessResourceFailureException("Unable to acquire JDBC Connection",
                    hibernateConnectionFailure(new SQLNonTransientConnectionException(
                            "Communications link failure", "08S01")));
        }

        private static JDBCConnectionException hibernateConnectionFailure(java.sql.SQLException cause) {
            return new JDBCConnectionException("Unable to acquire JDBC Connection", cause);
        }
    }
}
