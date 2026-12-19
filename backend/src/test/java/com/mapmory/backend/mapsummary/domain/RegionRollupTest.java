package com.mapmory.backend.mapsummary.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 저장된 지역별 기록 수를 지도에 칠할 지역으로 올려 센다.
 * 예전 네이티브 쿼리(RegionMapSummaryRepository)가 지키던 세는 규칙을 그대로 옮긴 것이다.
 */
@DisplayName("지역 올려 세기")
class RegionRollupTest {

    private static final long KOREA = 1;
    private static final long SEOUL = 11;
    private static final long JONGNO = 111;
    private static final long JUNG = 112;
    private static final long BUSAN = 12;
    private static final long JAPAN = 2;
    private static final long TOKYO = 21;
    private static final long SHINJUKU = 211;

    private final Hierarchy hierarchy = new Hierarchy()
            .country(KOREA)
            .child(SEOUL, KOREA, KOREA)
            .child(JONGNO, SEOUL, KOREA)
            .child(JUNG, SEOUL, KOREA)
            .child(BUSAN, KOREA, KOREA)
            .country(JAPAN)
            .child(TOKYO, JAPAN, JAPAN)
            .child(SHINJUKU, TOKYO, JAPAN);

    @Test
    @DisplayName("시군구 기록은 자기 지역, 바로 위 시도, 국가에 한 번씩 센다")
    void districtRecordCountsForDistrictProvinceAndCountry() {
        Map<Long, Long> totals = RegionRollup.rollUp(Map.of(JONGNO, 2L), hierarchy);

        assertThat(totals).containsExactlyInAnyOrderEntriesOf(Map.of(JONGNO, 2L, SEOUL, 2L, KOREA, 2L));
    }

    @Test
    @DisplayName("시도 기록은 바로 위 지역과 국가가 같으므로 국가에 한 번만 센다")
    void provinceRecordCountsForCountryOnce() {
        Map<Long, Long> totals = RegionRollup.rollUp(Map.of(SEOUL, 1L), hierarchy);

        assertThat(totals).containsExactlyInAnyOrderEntriesOf(Map.of(SEOUL, 1L, KOREA, 1L));
    }

    @Test
    @DisplayName("국가 기록은 국가에만 센다")
    void countryRecordCountsForCountryOnly() {
        Map<Long, Long> totals = RegionRollup.rollUp(Map.of(JAPAN, 3L), hierarchy);

        assertThat(totals).containsExactlyInAnyOrderEntriesOf(Map.of(JAPAN, 3L));
    }

    @Test
    @DisplayName("바로 위 지역이 자기 자신이어도 두 번 세지 않는다")
    void selfParentIsCountedOnce() {
        Hierarchy selfParent = new Hierarchy().child(7L, 7L, null);

        assertThat(RegionRollup.rollUp(Map.of(7L, 1L), selfParent))
                .containsExactlyInAnyOrderEntriesOf(Map.of(7L, 1L));
    }

    @Test
    @DisplayName("국가가 자기 자신이어도 두 번 세지 않는다")
    void selfRootIsCountedOnce() {
        Hierarchy selfRoot = new Hierarchy().child(7L, null, 7L);

        assertThat(RegionRollup.rollUp(Map.of(7L, 1L), selfRoot))
                .containsExactlyInAnyOrderEntriesOf(Map.of(7L, 1L));
    }

    @Test
    @DisplayName("여러 지역의 기록을 더하되 형제 시군구와 다른 국가는 섞지 않고, 기록이 닿지 않은 지역은 빼고 준다")
    void sumsAcrossRegionsWithoutMixingSiblingsOrCountries() {
        Map<Long, Long> totals = RegionRollup.rollUp(Map.of(
                KOREA, 1L,
                SEOUL, 1L,
                JONGNO, 2L,
                JUNG, 1L,
                SHINJUKU, 1L
        ), hierarchy);

        assertThat(totals).containsExactlyInAnyOrderEntriesOf(Map.of(
                KOREA, 5L,
                SEOUL, 4L,
                JONGNO, 2L,
                JUNG, 1L,
                JAPAN, 1L,
                TOKYO, 1L,
                SHINJUKU, 1L
        ));
        assertThat(totals).doesNotContainKey(BUSAN);
    }

    @Test
    @DisplayName("기록이 없으면 빈 결과다")
    void emptyWithoutRecords() {
        assertThat(RegionRollup.rollUp(Map.of(), hierarchy)).isEmpty();
    }

    private static final class Hierarchy implements RegionHierarchy {

        private final Map<Long, Long> parents = new HashMap<>();
        private final Map<Long, Long> roots = new HashMap<>();

        Hierarchy country(long id) {
            return child(id, null, null);
        }

        Hierarchy child(long id, Long parentId, Long rootId) {
            parents.put(id, parentId);
            roots.put(id, rootId);
            return this;
        }

        @Override
        public Long parentOf(Long regionId) {
            return parents.get(regionId);
        }

        @Override
        public Long rootOf(Long regionId) {
            return roots.get(regionId);
        }
    }
}
