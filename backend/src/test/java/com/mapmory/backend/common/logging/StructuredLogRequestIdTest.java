package com.mapmory.backend.common.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.mapmory.backend.auth.application.AppleWithdrawalService;
import com.mapmory.backend.auth.application.model.AppleReauthentication;
import com.mapmory.backend.auth.application.port.AppleRevocationPort;
import com.mapmory.backend.common.ProblemDetailFactory;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.handler.LockConflictExceptionHandler;
import com.mapmory.backend.common.handler.UnexpectedExceptionHandler;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.application.MemberService;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.hibernate.exception.JDBCConnectionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * dev·prod의 구조화 로그(logstash)로 실제 인코딩했을 때 처리기 로그가 한 줄로 남는지 본다. (#796)
 *
 * <p>구조화 로그는 MDC의 {@code requestId}를 JSON 필드로 자동으로 넣는다. 로그를 남길 때 같은 이름을
 * {@code addKeyValue}로 또 넣으면 인코더가 "already been written"으로 실패하고, logback은 그 줄을 콘솔·파일 모두에서 버린다.
 * 다른 로그 테스트는 {@link ListAppender}로 이벤트만 받아 인코더를 거치지 않으므로 이 실패를 보지 못한다.
 *
 * <p>인코더는 운영과 같은 Spring Boot {@link StructuredLogEncoder}를 쓴다. 이 인코더는 logback 컨텍스트에서 Spring
 * {@link Environment}를 찾으므로 테스트용 컨텍스트에 넣어 준다. 이벤트는 로그를 남기는 순간의 MDC를 담도록 받자마자 고정한다.
 */
class StructuredLogRequestIdTest {

    private static final String REQUEST_ID = "2d61f3d8-8643-4d2a-a992-6350bb004554";
    private static final Pattern REQUEST_ID_FIELD = Pattern.compile("\"requestId\"\\s*:");

    private final StructuredLogEncoder encoder = new StructuredLogEncoder();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>() {
        @Override
        protected void append(ILoggingEvent event) {
            event.prepareForDeferredProcessing();
            super.append(event);
        }
    };
    private Logger capturedLogger;

    @BeforeEach
    void setUp() {
        LoggerContext encoderContext = new LoggerContext();
        encoderContext.putObject(Environment.class.getName(), new MockEnvironment());
        encoder.setContext(encoderContext);
        encoder.setFormat("logstash");
        encoder.start();
        logs.start();
        MDC.put(RequestIdFilter.REQUEST_ID_MDC_KEY, REQUEST_ID);
    }

    @AfterEach
    void tearDown() {
        if (capturedLogger != null) {
            capturedLogger.detachAppender(logs);
        }
        MDC.remove(RequestIdFilter.REQUEST_ID_MDC_KEY);
        encoder.stop();
    }

    @Test
    @DisplayName("잠금 충돌 로그가 requestId를 한 번만 담은 JSON 한 줄로 남는다")
    void 잠금_충돌_로그() throws Exception {
        capture(LockConflictExceptionHandler.class);

        handlerMockMvc().perform(get("/test/lock-wait-timeout")).andExpect(status().isServiceUnavailable());

        assertSingleJsonLine("LOCK_WAIT_TIMEOUT");
    }

    @Test
    @DisplayName("풀 대기 초과 로그가 requestId를 한 번만 담은 JSON 한 줄로 남는다")
    void 풀_대기_초과_로그() throws Exception {
        capture(UnexpectedExceptionHandler.class);

        handlerMockMvc().perform(get("/test/pool-timeout")).andExpect(status().isServiceUnavailable());

        assertSingleJsonLine("DB_POOL_TIMEOUT");
    }

    // 애플 철회는 끝났는데 로컬 탈퇴가 실패한 경우. 사람이 처리해야 하는 실패라 로그가 꼭 남아야 한다.
    @Test
    @DisplayName("애플 탈퇴 실패 로그가 requestId를 한 번만 담은 JSON 한 줄로 남는다")
    void 애플_탈퇴_실패_로그() {
        capture(AppleWithdrawalService.class);
        MemberService memberService = mock(MemberService.class);
        AppleRevocationPort appleRevocationPort = mock(AppleRevocationPort.class);
        Member member = mock(Member.class);
        given(member.getProvider()).willReturn(AuthProvider.APPLE);
        given(member.isWithdrawn()).willReturn(false);
        given(member.getProviderId()).willReturn("apple-sub");
        given(memberService.findForWithdrawal(1L)).willReturn(member);
        given(appleRevocationPort.verify(any())).willReturn(new AppleReauthentication("apple-sub", "client-id"));
        willThrow(new IllegalStateException("simulated")).given(memberService).withdrawUnlinked(1L);

        try {
            new AppleWithdrawalService(memberService, appleRevocationPort).withdraw(1L, "identity", "code");
        } catch (BusinessException expected) {
            // APPLE_WITHDRAWAL_INCOMPLETE. 응답은 다른 테스트가 본다.
        }

        assertSingleJsonLine("APPLE_WITHDRAWAL_LOCAL_FAILED");
    }

    private void capture(Class<?> loggerOwner) {
        capturedLogger = (Logger) LoggerFactory.getLogger(loggerOwner);
        capturedLogger.addAppender(logs);
    }

    private void assertSingleJsonLine(String event) {
        List<String> lines = logs.list.stream()
                .map(logged -> new String(encoder.encode(logged), StandardCharsets.UTF_8).strip())
                .toList();

        assertThat(lines).singleElement().satisfies(line -> {
            assertThat(line).startsWith("{").endsWith("}").doesNotContain("\n");
            assertThat(line).contains("\"event\":\"" + event + "\"");
            assertThat(line).contains("\"" + REQUEST_ID + "\"");
            assertThat(countRequestIdFields(line)).isEqualTo(1);
        });
    }

    private static int countRequestIdFields(String line) {
        Matcher matcher = REQUEST_ID_FIELD.matcher(line);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static MockMvc handlerMockMvc() {
        ProblemDetailFactory problemDetailFactory = new ProblemDetailFactory();
        return MockMvcBuilders.standaloneSetup(new FailingController())
                .setControllerAdvice(
                        new UnexpectedExceptionHandler(problemDetailFactory),
                        new LockConflictExceptionHandler(problemDetailFactory))
                .build();
    }

    @RestController
    private static class FailingController {

        @GetMapping("/test/lock-wait-timeout")
        void lockWaitTimeout() {
            throw new CannotAcquireLockException("could not execute statement",
                    new SQLException("Lock wait timeout exceeded; try restarting transaction", "HY000", 1205));
        }

        @GetMapping("/test/pool-timeout")
        void poolTimeout() {
            throw new CannotCreateTransactionException("Could not open JPA EntityManager for transaction",
                    new JDBCConnectionException("Unable to acquire JDBC Connection",
                            new SQLTransientConnectionException(
                                    "HikariPool-1 - Connection is not available, request timed out after 500ms")));
        }
    }
}
