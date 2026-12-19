package com.mapmory.backend.statistics.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.statistics.domain.CalculatedStatistics.RegionTotal;
import com.mapmory.backend.statistics.domain.StatisticsRegion.Level;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 저장된 지역별 기록 수와 사진 수로 여행 통계를 계산한다.
 * 예전 네이티브 쿼리(TravelStatisticsRepository)가 지키던 규칙을 그대로 옮긴 것이다.
 */
@DisplayName("여행 통계 계산")
class TravelStatisticsCalculatorTest {

    private static final String KOREA_CODE = "KR";

    private final Map<Long, StatisticsRegion> regions = new HashMap<>();
    private final Map<Long, Long> counts = new LinkedHashMap<>();
    private long nextId = 1;

    @Nested
    @DisplayName("기록 수·사진 수·방문 국가를 셀 때")
    class Summary {

        @Test
        @DisplayName("현재 회원의 기록·사진·방문 국가·국내 시군구를 중복 없이 센다")
        void aggregatesStatistics() {
            scenario();

            CalculatedStatistics statistics = calculate(4);

            assertThat(statistics.recordCount()).isEqualTo(7);
            assertThat(statistics.mediaCount()).isEqualTo(4);
            assertThat(statistics.visitedKoreaDistrictCount()).isEqualTo(3);
            assertThat(statistics.visitedCountryCodes()).containsExactly("JP", "KR", "US");
            assertThat(statistics.visitedCountryCount()).isEqualTo(3);
        }

        @Test
        @DisplayName("국가에만 기록하면 그 국가를 방문 국가로 세고 국내 시군구는 0이다")
        void countryRecordsOnly() {
            StatisticsRegion japan = country("JP");
            StatisticsRegion korea = country(KOREA_CODE);
            record(japan, 2);
            record(korea, 1);

            CalculatedStatistics statistics = calculate(0);

            assertThat(statistics.recordCount()).isEqualTo(3);
            assertThat(statistics.visitedCountryCodes()).containsExactly("JP", "KR");
            assertThat(statistics.visitedKoreaDistrictCount()).isZero();
        }

        @Test
        @DisplayName("같은 시군구에 여러 번 기록해도 국내 시군구는 한 곳으로 센다")
        void sameDistrictCountsOnce() {
            StatisticsRegion korea = country(KOREA_CODE);
            StatisticsRegion seoul = province(korea, "11");
            record(district(seoul, "11110"), 3);

            assertThat(calculate(0).visitedKoreaDistrictCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("해외 시군구는 국내 시군구로 세지 않고, 해외 하위 지역의 국가를 방문 국가로 센다")
        void overseasDistrictIsNotKoreaDistrict() {
            StatisticsRegion japan = country("JP");
            record(district(province(japan, "JP-13"), "JP-13-104"), 1);

            CalculatedStatistics statistics = calculate(0);

            assertThat(statistics.visitedKoreaDistrictCount()).isZero();
            assertThat(statistics.visitedCountryCodes()).containsExactly("JP");
        }

        @Test
        @DisplayName("사진 수는 받은 값 그대로다")
        void mediaCountAsGiven() {
            record(country(KOREA_CODE), 1);

            assertThat(calculate(12).mediaCount()).isEqualTo(12);
        }

        @Test
        @DisplayName("기록이 없으면 0과 빈 목록이다")
        void emptyWithoutRecords() {
            country(KOREA_CODE);

            CalculatedStatistics statistics = calculate(0);

            assertThat(statistics.recordCount()).isZero();
            assertThat(statistics.mediaCount()).isZero();
            assertThat(statistics.visitedCountryCount()).isZero();
            assertThat(statistics.visitedKoreaDistrictCount()).isZero();
            assertThat(statistics.visitedCountryCodes()).isEmpty();
            assertThat(statistics.topRegions()).isEmpty();
        }
    }

    @Nested
    @DisplayName("상위 지역을 고를 때")
    class TopRegions {

        @Test
        @DisplayName("국내 시군구는 시도로, 국내 시도는 자기로, 해외는 국가로 묶어 기록 수 상위 3개를 준다")
        void groupsAndPicksTopThree() {
            Scenario scenario = scenario();

            assertThat(calculate(0).topRegions()).containsExactly(
                    new RegionTotal(scenario.seoul().id(), 3),
                    new RegionTotal(scenario.japan().id(), 2),
                    new RegionTotal(scenario.busan().id(), 1));
        }

        @Test
        @DisplayName("국내 시도에 저장한 기록은 국가가 아니라 그 시도로 묶는다")
        void koreaProvinceRecordGroupsToItself() {
            StatisticsRegion korea = country(KOREA_CODE);
            StatisticsRegion seoul = province(korea, "11");
            record(seoul, 2);

            assertThat(calculate(0).topRegions()).containsExactly(new RegionTotal(seoul.id(), 2));
        }

        @Test
        @DisplayName("국내 국가 기록은 대한민국으로 묶는다")
        void koreaCountryRecordGroupsToKorea() {
            StatisticsRegion korea = country(KOREA_CODE);
            record(korea, 2);

            assertThat(calculate(0).topRegions()).containsExactly(new RegionTotal(korea.id(), 2));
        }

        @Test
        @DisplayName("기록 수가 같으면 지역 ID가 작은 쪽이 먼저다")
        void tieBreaksByRegionId() {
            StatisticsRegion lowId = country("C3");
            StatisticsRegion middleId = country("C1");
            StatisticsRegion highId = country("C2");
            record(highId, 1);
            record(lowId, 1);
            record(middleId, 1);

            assertThat(calculate(0).topRegions()).containsExactly(
                    new RegionTotal(lowId.id(), 1),
                    new RegionTotal(middleId.id(), 1),
                    new RegionTotal(highId.id(), 1));
        }

        @Test
        @DisplayName("묶음 지역이 3개를 넘으면 기록 수가 많은 3개만 준다")
        void keepsOnlyThree() {
            record(country("A"), 4);
            record(country("B"), 1);
            record(country("C"), 3);
            record(country("D"), 2);
            record(country("E"), 5);

            assertThat(calculate(0).topRegions())
                    .extracting(RegionTotal::recordCount)
                    .containsExactly(5L, 4L, 3L);
        }
    }

    @Nested
    @DisplayName("계층에 없는 지역이 있을 때")
    class MissingRegion {

        @Test
        @DisplayName("계층에 없는 지역의 기록은 모든 값에서 뺀다")
        void skipsRecordsOfUnknownRegion() {
            StatisticsRegion korea = country(KOREA_CODE);
            record(korea, 1);
            counts.put(999_999L, 5L);

            CalculatedStatistics statistics = calculate(0);

            assertThat(statistics.recordCount()).isEqualTo(1);
            assertThat(statistics.topRegions()).containsExactly(new RegionTotal(korea.id(), 1));
        }

        @Test
        @DisplayName("기록 지역의 국가가 계층에 없으면 그 기록은 모든 값에서 뺀다")
        void skipsRecordsWhoseCountryIsUnknown() {
            StatisticsRegion orphan = add(null, 888_888L, "ORPHAN", Level.PROVINCE);
            record(orphan, 2);

            CalculatedStatistics statistics = calculate(0);

            assertThat(statistics.recordCount()).isZero();
            assertThat(statistics.visitedCountryCodes()).isEmpty();
            assertThat(statistics.topRegions()).isEmpty();
        }

        @Test
        @DisplayName("국내 시군구의 시도가 계층에 없으면 상위 지역에서만 빼고 기록 수와 국내 시군구에는 센다")
        void skipsOnlyTopRegionWhenProvinceIsUnknown() {
            StatisticsRegion korea = country(KOREA_CODE);
            StatisticsRegion district = add(777_777L, korea.id(), "11110", Level.DISTRICT);
            record(district, 2);

            CalculatedStatistics statistics = calculate(0);

            assertThat(statistics.recordCount()).isEqualTo(2);
            assertThat(statistics.visitedKoreaDistrictCount()).isEqualTo(1);
            assertThat(statistics.visitedCountryCodes()).containsExactly(KOREA_CODE);
            assertThat(statistics.topRegions()).isEmpty();
        }
    }

    /** 예전 리포지토리 테스트와 같은 시나리오다. 다른 회원 기록은 창구가 이미 거르므로 여기에는 없다. */
    private Scenario scenario() {
        StatisticsRegion korea = country(KOREA_CODE);
        StatisticsRegion seoul = province(korea, "11");
        StatisticsRegion busan = province(korea, "26");
        StatisticsRegion japan = country("JP");
        StatisticsRegion tokyo = province(japan, "JP-13");
        record(district(seoul, "11680"), 2);
        record(district(seoul, "11110"), 1);
        record(district(busan, "26350"), 1);
        record(japan, 1);
        record(district(tokyo, "JP-13-104"), 1);
        record(country("US"), 1);
        return new Scenario(seoul, busan, japan);
    }

    private CalculatedStatistics calculate(long mediaCount) {
        return TravelStatisticsCalculator.calculate(Map.copyOf(counts), mediaCount, Map.copyOf(regions), KOREA_CODE);
    }

    private void record(StatisticsRegion region, long count) {
        counts.merge(region.id(), count, Long::sum);
    }

    private StatisticsRegion country(String code) {
        return add(null, null, code, Level.COUNTRY);
    }

    private StatisticsRegion province(StatisticsRegion country, String code) {
        return add(country.id(), country.id(), code, Level.PROVINCE);
    }

    private StatisticsRegion district(StatisticsRegion province, String code) {
        return add(province.id(), province.rootId(), code, Level.DISTRICT);
    }

    private StatisticsRegion add(Long parentId, Long rootId, String code, Level level) {
        StatisticsRegion region = new StatisticsRegion(nextId++, parentId, rootId, code, level);
        regions.put(region.id(), region);
        return region;
    }

    private record Scenario(StatisticsRegion seoul, StatisticsRegion busan, StatisticsRegion japan) {
    }
}
