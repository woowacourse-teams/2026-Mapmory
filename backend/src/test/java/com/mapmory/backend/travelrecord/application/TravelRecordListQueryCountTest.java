package com.mapmory.backend.travelrecord.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.support.SqlStatementCounter;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 목록 한 페이지가 보내는 SQL 수는 페이지 안 지역이 몇 곳이든 같아야 한다.
 *
 * <p>기록의 지역은 기본 즉시 로딩이다. 목록 쿼리가 지역을 함께 읽지 않으면 서로 다른 지역마다 SQL이 하나씩 더 나간다
 * (dev 측정 2026-12-04: 기록 1만·지역 300인 회원의 목록 한 번에 SQL 25개).
 */
class TravelRecordListQueryCountTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);
    private static final int PAGE_SIZE = 20;

    @Autowired
    private TravelRecordService travelRecordService;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void 페이지_안_지역이_한_곳이든_스무_곳이든_SQL_수가_같다() {
        List<Region> districts = koreanDistricts(PAGE_SIZE);
        Member oneRegion = memberWithRecords(List.of(districts.getFirst()));
        Member manyRegions = memberWithRecords(districts);
        SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);

        long forOne = counter.count(() -> travelRecordService.findAll(oneRegion, null, null, null, null, 0, PAGE_SIZE));
        long forMany = counter.count(() -> travelRecordService.findAll(manyRegions, null, null, null, null, 0, PAGE_SIZE));

        assertThat(forMany).as("지역 수만큼 SQL이 늘면 N+1이다").isEqualTo(forOne);
        assertThat(forMany).as("페이지, 개수, 회원, 사진 요약, 태그").isLessThanOrEqualTo(5);
    }

    @Test
    void 국가로_거른_목록도_지역_수와_상관없이_SQL_수가_같다() {
        List<Region> districts = koreanDistricts(PAGE_SIZE);
        Member oneRegion = memberWithRecords(List.of(districts.getFirst()));
        Member manyRegions = memberWithRecords(districts);
        SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);

        long forOne = counter.count(() -> travelRecordService.findAll(oneRegion, "KR", null, null, null, 0, PAGE_SIZE));
        long forMany = counter.count(() -> travelRecordService.findAll(manyRegions, "KR", null, null, null, 0, PAGE_SIZE));

        assertThat(forMany).isEqualTo(forOne);
    }

    @Test
    void 지역을_함께_읽어도_항목의_지역_이름과_전체_개수가_그대로다() {
        List<Region> districts = koreanDistricts(PAGE_SIZE + 1);
        Member member = memberWithRecords(districts);

        TravelRecordSummaries page = travelRecordService.findAll(member, null, null, null, null, 0, PAGE_SIZE);

        assertThat(page.listPage().entries()).hasSize(PAGE_SIZE);
        assertThat(page.listPage().totalElements()).isEqualTo(PAGE_SIZE + 1);
        assertThat(page.listPage().entries())
                .extracting(TravelRecordListPage.Entry::regionName)
                .containsAnyElementsOf(districts.stream().map(Region::getName).toList())
                .doesNotContainNull();
    }

    // 한 지역에 기록 PAGE_SIZE개를 두거나, 지역마다 하나씩 둔다. 어느 쪽이든 첫 페이지는 PAGE_SIZE개가 차서 개수 쿼리도 나간다.
    private Member memberWithRecords(List<Region> regions) {
        Member member = memberRepository.save(Member.of("목록 회원", UUID.randomUUID()));
        for (int i = 0; i < Math.max(PAGE_SIZE, regions.size()); i++) {
            Region region = regions.get(i % regions.size());
            travelRecordRepository.save(TravelRecord.of(
                    member, region, "기록" + i, "본문", LocalDate.of(2026, 3, 1), null, TODAY));
        }
        return member;
    }

    private List<Region> koreanDistricts(int count) {
        List<Long> ids = jdbcTemplate.queryForList("""
                SELECT d.id
                FROM region d
                JOIN region c ON c.id = d.root_id
                WHERE d.region_type = 'DISTRICT' AND c.region_code = 'KR'
                ORDER BY d.id
                LIMIT ?
                """, Long.class, count);
        assertThat(ids).hasSize(count);
        return regionRepository.findAllById(ids);
    }
}
