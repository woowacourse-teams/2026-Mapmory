package com.mapmory.backend.travelrecord.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.CompositeQueryExecutionListener;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import net.ttddyy.dsproxy.proxy.ParameterSetOperation;
import net.ttddyy.dsproxy.support.ProxyDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 일지 목록 한 페이지(회원의 기록을 created_at 내림차순으로 20개)는 정렬 없이 인덱스를 거꾸로 읽어야 한다.
 *
 * <p>(member_id, created_at) 인덱스가 없으면 회원의 기록을 모두 읽고 정렬한다(EXPLAIN의 Extra에 Using filesort).
 * 기록 수에 비례해 느려진다(기록 1만인 회원에서 약 22ms, dev 2026-12-04).
 *
 * <p>손으로 줄인 쿼리가 아니라 목록 리포지토리 메서드가 실제로 보낸 SQL(지역 JOIN FETCH, 태그 조건 포함)을 잡아 그대로 EXPLAIN한다.
 * 목록 쿼리에 조인·조건이 더해져 정렬로 돌아가면 이 테스트가 잡는다.
 */
class TravelRecordListIndexTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);
    private static final int PAGE_SIZE = 20;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Test
    void 회원의_목록_첫_페이지는_정렬_없이_인덱스로_읽는다() {
        Member member = memberRepository.save(Member.of("목록 회원", UUID.randomUUID()));
        Long provinceId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM region WHERE region_type = 'PROVINCE'", Long.class);
        Region region = regionRepository.findById(provinceId).orElseThrow();
        for (int i = 0; i < 100; i++) {
            travelRecordRepository.save(TravelRecord.of(
                    member, region, "기록" + i, "본문", LocalDate.of(2026, 3, 1), null, TODAY));
        }
        jdbcTemplate.execute("ANALYZE TABLE travel_record");

        CapturedSql page = capturePageQuery(() -> travelRecordRepository.findByMemberIdAndOptionalTagId(
                member.getId(), null, PageRequest.of(0, PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt"))));
        List<Map<String, Object>> plan = jdbcTemplate.queryForList("EXPLAIN " + page.sql(), page.args().toArray());

        assertThat(plan.getFirst().get("key"))
                .as("목록 페이지 쿼리는 기록 표에서 시작해 새 인덱스를 써야 한다: %s", plan)
                .isEqualTo("idx_record_member_created");
        assertThat(plan).allSatisfy(row -> assertThat(String.valueOf(row.get("Extra")))
                .as("정렬·임시 표 없이 읽어야 한다: %s", plan)
                .doesNotContain("filesort")
                .doesNotContain("temporary"));
    }

    // 목록 메서드가 보낸 SQL 중 기록 표를 정렬해 읽는 페이지 쿼리(개수 쿼리가 아닌 것)를 잡는다.
    private CapturedSql capturePageQuery(Runnable action) {
        List<CapturedSql> captured = new CopyOnWriteArrayList<>();
        QueryExecutionListener listener = new QueryExecutionListener() {
            @Override
            public void beforeQuery(ExecutionInfo execInfo, List<QueryInfo> queryInfoList) {
                for (QueryInfo queryInfo : queryInfoList) {
                    List<Object> args = queryInfo.getParametersList().isEmpty()
                            ? List.of()
                            : arguments(queryInfo.getParametersList().getFirst());
                    captured.add(new CapturedSql(queryInfo.getQuery(), args));
                }
            }

            @Override
            public void afterQuery(ExecutionInfo execInfo, List<QueryInfo> queryInfoList) {
            }
        };
        CompositeQueryExecutionListener listeners =
                (CompositeQueryExecutionListener) ((ProxyDataSource) dataSource).getProxyConfig().getQueryListener();
        listeners.addListener(listener);
        try {
            action.run();
        } finally {
            listeners.getListeners().remove(listener);
        }
        return captured.stream()
                .filter(sql -> sql.sql().toLowerCase().contains("travel_record")
                        && sql.sql().toLowerCase().contains("order by"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("목록 페이지 쿼리를 잡지 못했다: " + captured));
    }

    private static List<Object> arguments(List<ParameterSetOperation> operations) {
        List<ParameterSetOperation> sorted = new ArrayList<>(operations);
        sorted.sort(Comparator.comparingInt(operation -> (Integer) operation.getArgs()[0]));
        List<Object> args = new ArrayList<>();
        for (ParameterSetOperation operation : sorted) {
            args.add("setNull".equals(operation.getMethod().getName()) ? null : operation.getArgs()[1]);
        }
        return args;
    }

    private record CapturedSql(String sql, List<Object> args) {
    }
}
