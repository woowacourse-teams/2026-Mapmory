package com.mapmory.backend.common.monitoring.db;

import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.group.application.AlbumQueryService;
import com.mapmory.backend.group.application.AlbumService;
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
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 측정 전용. 머지하지 않는다(문서 21 0단계를 개발 서버 대신 CI에서).
 *
 * <p>앨범 상세(서명 전)를 만드는 SQL의 수와 DB 시간을 앨범 크기별로 잰다. 선택지 B는 이 SQL을 그룹 잠금 안으로 옮긴다.
 * 개발 서버와 같은 계측({@link RequestDbUsage}, 로그의 dbQueryCount·dbTimeMs)을 쓰고, 기록마다 사진 5장(개발 서버 시드와 같음)이다.
 *
 * <p>CI와 개발 서버(RDS db.t4g.micro, 네트워크 왕복)는 다르므로 같은 실행에서 개발 서버에서 잰 흐름을 한 번 더 잰다(보정).
 * 개발 서버 문서 15 3절: 앨범 1 + 기록 20개를 차례로 담을 때 담기 DB 시간 평균 21ms, 최대 27ms(#801 전, 상세까지 한 트랜잭션).
 * 지금 코드의 담기는 쓰기 + 커밋 뒤 상세라 SQL 묶음은 같다.
 *
 * <p>결과를 CI 로그에 남기려고 마지막에 일부러 실패한다(테스트 로그는 실패만 찍는다).
 */
class AlbumDetailDbTimeMeasurementTest extends IntegrationTest {

    private static final int WARMUP = 3;
    private static final int RUNS = 20;
    private static final int PHOTOS_PER_RECORD = 5;
    private static final List<Integer> ALBUM_SIZES = List.of(1, 11, 20, 27, 30, 70);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);

    @Autowired
    private ObservationRegistry observationRegistry;

    @Autowired
    private AlbumService albumService;

    @Autowired
    private AlbumQueryService albumQueryService;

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

    @Test
    void 앨범_크기별_서명_전_상세의_SQL_수와_DB_시간() {
        willAnswer(invocation -> new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300))
                .given(recordMediaUrlService).createViewUrl(anyString());
        Long regionId = jdbcTemplate.queryForObject(
                "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1", Long.class);
        Region region = regionRepository.findById(regionId).orElseThrow();
        StringBuilder report = new StringBuilder("\n[측정 결과] 단위 ms, 각 ").append(RUNS).append("번\n");

        // 보정: 개발 서버 문서 15 3절과 같은 흐름. 앨범을 기록 1개로 열고 20개를 차례로 담는다.
        Member calibrationOwner = socialMember();
        Long calibrationGroup = groupOf(calibrationOwner);
        Long calibrationAlbum = albumService.open(calibrationOwner.getId(), calibrationGroup,
                record(calibrationOwner, region), null, null).id();
        List<long[]> adds = new ArrayList<>();
        for (int i = 0; i < RUNS; i++) {
            Long recordId = record(calibrationOwner, region);
            adds.add(measure(() -> albumService.addEntry(calibrationOwner.getId(), calibrationGroup, calibrationAlbum, recordId)));
        }
        report.append(line("보정: 담기(앨범 1→21), 개발 서버 평균 21 / 최대 27", adds));

        for (int size : ALBUM_SIZES) {
            Member owner = socialMember();
            Long groupId = groupOf(owner);
            Long albumId = albumService.open(owner.getId(), groupId, record(owner, region), null, null).id();
            for (int i = 1; i < size; i++) {
                albumService.addEntry(owner.getId(), groupId, albumId, record(owner, region));
            }
            for (int i = 0; i < WARMUP; i++) {
                measure(() -> albumQueryService.detailAfterWrite(owner.getId(), groupId, albumId));
            }
            List<long[]> details = new ArrayList<>();
            for (int i = 0; i < RUNS; i++) {
                details.add(measure(() -> albumQueryService.detailAfterWrite(owner.getId(), groupId, albumId)));
            }
            report.append(line("상세(서명 전 SQL): 기록 " + size + "개 × 사진 " + PHOTOS_PER_RECORD, details));
        }

        fail(report.toString());
    }

    private long[] measure(Runnable action) {
        ServerRequestObservationContext context = new ServerRequestObservationContext(
                new MockHttpServletRequest("POST", "/measure"), new MockHttpServletResponse());
        Observation observation = Observation.createNotStarted(
                new DefaultServerRequestObservationConvention(), () -> context, observationRegistry).start();
        try {
            action.run();
            RequestDbUsage usage = RequestDbUsage.current();
            return new long[]{usage.queryCount(), usage.dbTimeNanos()};
        } finally {
            observation.stop();
        }
    }

    private String line(String label, List<long[]> samples) {
        List<Double> millis = samples.stream().map(s -> s[1] / 1_000_000.0).sorted().toList();
        double average = millis.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double p95 = millis.get((int) Math.ceil(millis.size() * 0.95) - 1);
        long queries = samples.getFirst()[0];
        return "%s | SQL %d개 | 평균 %.1f / 중간 %.1f / p95 %.1f / 최대 %.1f%n".formatted(
                label, queries, average, millis.get(millis.size() / 2), p95, millis.getLast());
    }

    private Long record(Member member, Region region) {
        TravelRecord record = TravelRecord.of(member, region, "도쿄", "본문", LocalDate.of(2026, 3, 1), null, TODAY);
        record.synchronizeMedia(ObjectKeys.from(IntStream.range(0, PHOTOS_PER_RECORD)
                .mapToObj(i -> "travel-records/" + member.getId() + "/" + UUID.randomUUID() + ".jpg")
                .toList()));
        return travelRecordRepository.save(record).getId();
    }

    private Long groupOf(Member member) {
        return travelGroupRepository.save(TravelGroup.create("측정", member.getId(), LocalDateTime.now())).getId();
    }

    private Member socialMember() {
        return memberRepository.save(
                Member.ofOAuth(AuthProvider.KAKAO, UUID.randomUUID().toString(), "회원", UUID.randomUUID()));
    }
}
