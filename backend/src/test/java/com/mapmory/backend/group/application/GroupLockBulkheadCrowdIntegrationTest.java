package com.mapmory.backend.group.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.group.domain.TravelGroup;
import com.mapmory.backend.group.domain.TravelGroupRepository;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.travelrecord.api.ExpiringUrl;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.test.context.TestPropertySource;

/**
 * 평소 몰림: 같은 앨범에 30개가 동시에 와도 커넥션은 그룹당 3개까지만 쓰고 모두 성공한다(문서 24).
 *
 * <p>12/21 우테코 내부 서버에서 같은 앨범 동시 담기 30개는 150요청 모두 성공했다(장애 주입 없음). 벌크헤드가 이걸 나쁘게 하면 안 된다.
 *
 * <p>"몇 초 안에 끝나는가"로 보면 CI 장비 속도에 따라 흔들린다(테스트 커넥션 대기 0.5초). 그래서 시간 대신 구조를 본다.
 * <ul>
 *   <li>줄 대기 한도를 이 클래스만 10초로 둬 처리 속도가 결과를 정하지 않게 한다. 운영 값(1.5초)이 충분한지는 서버 재측정이 본다.</li>
 *   <li>담기 요청 스레드("crowd-")가 동시에 쥔 커넥션 수의 최댓값을 센다. 다른 스레드(배치 등)의 커넥션은 세지 않는다.
 *       커넥션을 빌릴 때 올리고 돌려줄 때(close) 내리므로 놓치는 순간이 없다.</li>
 * </ul>
 *
 * <p>DataSource를 감싸는 설정과 줄 대기 한도를 이 클래스에만 두므로 컨텍스트를 따로 띄운다.
 */
@Import(GroupLockBulkheadCrowdIntegrationTest.CountCrowdConnections.class)
@TestPropertySource(properties = "group.lock-bulkhead.wait=10s")
class GroupLockBulkheadCrowdIntegrationTest extends IntegrationTest {

    private static final String CROWD = "crowd-";
    private static final AtomicInteger HELD = new AtomicInteger();
    private static final AtomicInteger MAX_HELD = new AtomicInteger();
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);

    @Autowired
    private AlbumService albumService;

    @Autowired
    private TravelGroupRepository travelGroupRepository;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final AtomicInteger threadNumber = new AtomicInteger();
    private final ExecutorService executor = Executors.newFixedThreadPool(30,
            runnable -> new Thread(runnable, CROWD + threadNumber.incrementAndGet()));

    @BeforeEach
    void setUp() {
        willAnswer(invocation -> new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300))
                .given(recordMediaUrlService).createViewUrl(anyString());
        HELD.set(0);
        MAX_HELD.set(0);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        executor.shutdownNow();
        executor.awaitTermination(10, TimeUnit.SECONDS);
    }

    @Test
    void 같은_앨범에_30개가_동시에_와도_커넥션은_3개까지만_쓰고_모두_성공한다() throws Exception {
        Long regionId = jdbcTemplate.queryForObject(
                "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1", Long.class);
        Region region = regionRepository.findById(regionId).orElseThrow();
        Member owner = memberRepository.save(
                Member.ofOAuth(AuthProvider.KAKAO, UUID.randomUUID().toString(), "회원", UUID.randomUUID()));
        Long groupId = travelGroupRepository.save(TravelGroup.create("제주 가족", owner.getId(), LocalDateTime.now())).getId();
        Long albumId = albumService.open(owner.getId(), groupId, record(owner, region), "제주", null).id();
        List<Long> records = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            records.add(record(owner, region));
        }

        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (Long recordId : records) {
            futures.add(executor.submit(() -> {
                start.await();
                try {
                    albumService.addEntry(owner.getId(), groupId, albumId, recordId);
                    return "OK";
                } catch (RuntimeException exception) {
                    return exception.getClass().getSimpleName();
                }
            }));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> future : futures) {
            outcomes.add(future.get(30, TimeUnit.SECONDS));
        }

        assertThat(outcomes).containsOnly("OK");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM album_entry WHERE album_id = ?", Integer.class, albumId)).isEqualTo(31);
        assertThat(MAX_HELD.get()).as("담기 요청이 동시에 쥔 커넥션 수의 최댓값").isLessThanOrEqualTo(3);
    }

    private Long record(Member member, Region region) {
        TravelRecord record = TravelRecord.of(member, region, "제주", "본문", LocalDate.of(2026, 3, 1), null, TODAY);
        record.synchronizeMedia(ObjectKeys.from(List.of("travel-records/" + member.getId() + "/" + UUID.randomUUID() + ".jpg")));
        return travelRecordRepository.save(record).getId();
    }

    @TestConfiguration
    static class CountCrowdConnections {

        @Bean
        static BeanPostProcessor countCrowdConnectionsDataSource() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof DataSource dataSource && !(bean instanceof CountingDataSource)) {
                        return new CountingDataSource(dataSource);
                    }
                    return bean;
                }
            };
        }
    }

    // "crowd-" 스레드가 빌린 커넥션만 센다. close()에서 내린다.
    static class CountingDataSource extends DelegatingDataSource {

        CountingDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            if (!Thread.currentThread().getName().startsWith(CROWD)) {
                return connection;
            }
            MAX_HELD.accumulateAndGet(HELD.incrementAndGet(), Math::max);
            boolean[] closed = {false};
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("close") && !closed[0]) {
                            closed[0] = true;
                            HELD.decrementAndGet();
                        }
                        try {
                            return method.invoke(connection, args);
                        } catch (InvocationTargetException exception) {
                            throw exception.getCause();
                        }
                    });
        }
    }
}
