package com.mapmory.backend.travelrecord.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 일지 목록 한 페이지(회원의 기록을 created_at 내림차순으로 20개)는 정렬 없이 인덱스를 거꾸로 읽어야 한다.
 *
 * <p>(member_id, created_at) 인덱스가 없으면 회원의 기록을 모두 읽고 정렬한다(EXPLAIN의 Extra에 Using filesort).
 * 기록 수에 비례해 느려진다(기록 1만인 회원에서 약 22ms, dev 2026-12-04).
 */
class TravelRecordListIndexTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

        Map<String, Object> plan = jdbcTemplate.queryForMap("""
                EXPLAIN
                SELECT tr.id
                FROM travel_record tr
                WHERE tr.member_id = ?
                ORDER BY tr.created_at DESC
                LIMIT 20
                """, member.getId());

        assertThat(plan.get("key")).isEqualTo("idx_record_member_created");
        assertThat(String.valueOf(plan.get("Extra"))).doesNotContain("filesort");
    }
}
