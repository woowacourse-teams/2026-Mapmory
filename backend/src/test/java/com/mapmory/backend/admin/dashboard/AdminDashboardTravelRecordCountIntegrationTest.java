package com.mapmory.backend.admin.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.admin.dashboard.dto.AdminDashboardResponse;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 관리자 대시보드의 기록·사진 수를 고정한다. 기록 조회를 travelrecord 창구로 옮기기 전후에 같은 결과인지 보는 특성 테스트다.
 *
 * <p>공유 컨테이너에 다른 데이터가 있을 수 있어 늘어난 수만 본다.
 */
@DisplayName("관리자 대시보드 기록·사진 수")
class AdminDashboardTravelRecordCountIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @Autowired
    private AdminDashboardService adminDashboardService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("전체 기록 수, 기간 안에 만든 기록 수, 전체 사진 수가 회원과 관계없이 늘어난 만큼 늘어난다")
    void countsRecordsAndPhotosOfAllMembers() {
        AdminDashboardResponse before = adminDashboardService.getDashboard(null, null);
        Region region = anyRegion();
        Member first = memberRepository.save(Member.of("대시보드 회원", UUID.randomUUID()));
        Member second = memberRepository.save(Member.of("대시보드 다른 회원", UUID.randomUUID()));
        record(first, region, 2);
        record(first, region, 0);
        record(second, region, 3);

        AdminDashboardResponse after = adminDashboardService.getDashboard(null, null);

        assertThat(after.travelRecords().total() - before.travelRecords().total()).isEqualTo(3);
        assertThat(after.travelRecords().createdInPeriod() - before.travelRecords().createdInPeriod()).isEqualTo(3);
        assertThat(after.photos().total() - before.photos().total()).isEqualTo(5);
    }

    @Test
    @DisplayName("지나간 기간에는 방금 만든 기록을 세지 않는다")
    void pastPeriodExcludesNewRecords() {
        LocalDate past = LocalDate.of(2020, 1, 1);
        AdminDashboardResponse before = adminDashboardService.getDashboard(past, past);
        Member member = memberRepository.save(Member.of("지난 기간 회원", UUID.randomUUID()));
        record(member, anyRegion(), 1);

        AdminDashboardResponse after = adminDashboardService.getDashboard(past, past);

        assertThat(after.travelRecords().createdInPeriod()).isEqualTo(before.travelRecords().createdInPeriod());
        assertThat(after.travelRecords().total() - before.travelRecords().total()).isEqualTo(1);
    }

    private Region anyRegion() {
        Long provinceId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM region WHERE region_type = 'PROVINCE'", Long.class);
        return regionRepository.findById(provinceId).orElseThrow();
    }

    // 사진 없는 기록은 이제 새로 만들 수 없지만 예전 기록으로 남아 있어 그대로 만든다.
    private void record(Member member, Region region, int photoCount) {
        TravelRecord record = TravelRecord.of(member, region, "대시보드 기록", "본문", TODAY, null, TODAY);
        if (photoCount > 0) {
            record.synchronizeMedia(ObjectKeys.from(IntStream.range(0, photoCount)
                    .mapToObj(i -> "travel-records/" + member.getId() + "/" + UUID.randomUUID() + ".jpg")
                    .toList()));
        }
        travelRecordRepository.save(record);
    }
}
