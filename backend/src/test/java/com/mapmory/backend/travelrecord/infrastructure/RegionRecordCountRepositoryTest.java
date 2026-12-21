package com.mapmory.backend.travelrecord.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.mapmory.backend.member.Member;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.support.MySqlTestContainerSupport;
import com.mapmory.backend.tag.Tag;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordTag;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 지도 요약이 쓰는 지역별 기록 수 쿼리. 올려 세기는 지도 요약(RegionRollup)이 메모리에서 하므로 여기서는 저장된 지역 그대로 센다.
 */
@DataJpaTest
@DisplayName("지역별 기록 수 Repository")
class RegionRecordCountRepositoryTest extends MySqlTestContainerSupport {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private RegionRecordCountRepository regionRecordCountRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("이 회원의 기록만 저장된 지역별로 세고, 위 지역으로 올려 세지 않는다")
    void countsOwnRecordsByStoredRegion() {
        Member member = member("회원");
        Member otherMember = member("다른 회원");
        Region country = country("C1");
        Region province = province(country, "C1-P1");
        Region district = district(province, "C1-P1-D1");
        saveRecords(member, province, 2);
        saveRecords(member, district, 1);
        saveRecords(otherMember, province, 1);
        saveRecords(otherMember, country, 1);
        flushAndClear();

        assertThat(regionRecordCountRepository.countByRegion(member.getId(), null))
                .extracting(RegionRecordCountRepository.Row::getRegionId, RegionRecordCountRepository.Row::getRecordCount)
                .containsExactlyInAnyOrder(tuple(province.getId(), 2L), tuple(district.getId(), 1L));
    }

    @Test
    @DisplayName("태그를 주면 그 태그가 붙은 기록만 센다")
    void countsOnlyTaggedRecords() {
        Member member = member("태그 회원");
        Region country = country("C2");
        Region province = province(country, "C2-P1");
        Tag selectedTag = persist(Tag.of(member, "가족"));
        Tag otherTag = persist(Tag.of(member, "친구"));
        TravelRecord selected = persist(record(member, province, "선택 기록"));
        TravelRecord selectedInCountry = persist(record(member, country, "국가 선택 기록"));
        TravelRecord other = persist(record(member, province, "다른 태그 기록"));
        persist(record(member, province, "태그 없는 기록"));
        persist(TravelRecordTag.of(selected, selectedTag));
        persist(TravelRecordTag.of(selectedInCountry, selectedTag));
        persist(TravelRecordTag.of(other, otherTag));
        flushAndClear();

        assertThat(regionRecordCountRepository.countByRegion(member.getId(), selectedTag.getId()))
                .extracting(RegionRecordCountRepository.Row::getRegionId, RegionRecordCountRepository.Row::getRecordCount)
                .containsExactlyInAnyOrder(tuple(province.getId(), 1L), tuple(country.getId(), 1L));
    }

    @Test
    @DisplayName("기록이 없는 회원은 빈 결과다")
    void emptyForMemberWithoutRecords() {
        Member member = member("기록 없는 회원");
        saveRecords(member("다른 회원"), country("C3"), 1);
        flushAndClear();

        assertThat(regionRecordCountRepository.countByRegion(member.getId(), null)).isEmpty();
    }

    @Test
    @DisplayName("회원 인덱스로만 찾고, 지역 표와 조인하지 않으며 해시 조인이 없다")
    void usesMemberIndexWithoutRegionJoin() throws NoSuchMethodException {
        // 예전 쿼리는 region과 OR로 조인했을 때 MySQL이 조건 없는 해시 조인을 골라 기록 5,000건에서 248만 줄을 만들었다(ADR 0009).
        Member member = member("실행 계획 회원");
        saveRecords(member, country("C4"), 3);
        flushAndClear();
        String sql = RegionRecordCountRepository.class
                .getMethod("countByRegion", Long.class, Long.class)
                .getAnnotation(Query.class)
                .value();

        String plan = jdbcTemplate.queryForObject("EXPLAIN FORMAT=TREE " + sql
                .replace(":memberId", String.valueOf(member.getId()))
                .replace(":tagId", "NULL"), String.class);

        assertThat(sql).doesNotContainPattern("(?i)\\bjoin\\s+region\\b");
        assertThat(plan)
                .contains("idx_record_member_region")
                .doesNotContainIgnoringCase("hash join");
    }

    private Member member(String name) {
        return persist(Member.of(name, UUID.randomUUID()));
    }

    private Region country(String code) {
        return persist(Region.of(null, null, code, code + " 국가", RegionType.COUNTRY));
    }

    private Region province(Region country, String code) {
        return persist(Region.of(country, country, code, code + " 시도", RegionType.PROVINCE));
    }

    private Region district(Region province, String code) {
        return persist(Region.of(province, province.getRoot(), code, code + " 시군구", RegionType.DISTRICT));
    }

    private void saveRecords(Member member, Region region, int count) {
        for (int sequence = 1; sequence <= count; sequence++) {
            persist(record(member, region, "테스트 기록 " + sequence));
        }
    }

    private TravelRecord record(Member member, Region region, String title) {
        return TravelRecord.of(member, region, title, "내용", LocalDate.of(2026, 8, 11), null, TODAY);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private <T> T persist(T entity) {
        entityManager.persist(entity);
        return entity;
    }
}
