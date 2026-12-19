package com.mapmory.backend.travelrecord.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.member.Member;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.support.MySqlTestContainerSupport;
import com.mapmory.backend.travelrecord.domain.RecordMedia;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

/**
 * 통계가 쓰는 회원 사진 수 쿼리. 예전 통계 쿼리의 사진 수 서브쿼리와 같게, 지역과 관계없이 회원 기록에 달린 사진을 모두 센다.
 */
@DataJpaTest
@DisplayName("회원 사진 수 Repository")
class RecordMediaCountRepositoryTest extends MySqlTestContainerSupport {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private RecordMediaCountRepository recordMediaCountRepository;

    @Test
    @DisplayName("이 회원의 기록에 달린 사진만 모두 센다")
    void countsOwnMediaOnly() {
        Member member = member("회원");
        Member otherMember = member("다른 회원");
        Region country = country("M1");
        Region province = province(country, "M1-P1");
        saveMedia(record(member, country), 2);
        saveMedia(record(member, province), 1);
        saveMedia(record(otherMember, country), 3);
        flushAndClear();

        assertThat(recordMediaCountRepository.countByMemberId(member.getId())).isEqualTo(3);
    }

    @Test
    @DisplayName("사진이 없는 기록은 사진 수에 더하지 않는다")
    void recordWithoutMediaAddsNothing() {
        Member member = member("사진 없는 기록 회원");
        Region country = country("M2");
        saveMedia(record(member, country), 1);
        record(member, country);
        flushAndClear();

        assertThat(recordMediaCountRepository.countByMemberId(member.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("기록이 없는 회원은 0이다")
    void zeroForMemberWithoutRecords() {
        Member member = member("기록 없는 회원");
        saveMedia(record(member("다른 회원"), country("M3")), 2);
        flushAndClear();

        assertThat(recordMediaCountRepository.countByMemberId(member.getId())).isZero();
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

    private TravelRecord record(Member member, Region region) {
        return persist(TravelRecord.of(member, region, "기록", "내용", LocalDate.of(2026, 8, 11), null, TODAY));
    }

    private void saveMedia(TravelRecord travelRecord, int count) {
        for (int sequence = 0; sequence < count; sequence++) {
            persist(RecordMedia.of(travelRecord, "travel-records/test/" + UUID.randomUUID() + ".jpg", null, sequence));
        }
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
