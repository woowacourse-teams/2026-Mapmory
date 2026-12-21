package com.mapmory.backend.mapsummary.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mapmory.backend.common.cache.DeploymentCacheControl;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.monitoring.OperationTimer;
import com.mapmory.backend.mapsummary.domain.LevelPolicy;
import com.mapmory.backend.mapsummary.domain.MapColorLevel;
import com.mapmory.backend.mapsummary.infrastructure.MapSummaryCache;
import com.mapmory.backend.mapsummary.infrastructure.MapSummaryCacheProperties;
import com.mapmory.backend.region.application.RegionResolver;
import com.mapmory.backend.region.application.RegionTree;
import com.mapmory.backend.region.domain.RegionNode;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.region.exception.RegionErrorCode;
import com.mapmory.backend.tag.TagErrorCode;
import com.mapmory.backend.travelrecord.api.RegionRecordCount;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Region 지도 요약 서비스")
class RegionMapSummaryServiceTest {

    private static final Long MEMBER_ID = 10L;
    private static final RegionNode KOREA = new RegionNode(1L, null, null, "KR", "대한민국", RegionType.COUNTRY);
    private static final RegionNode JEJU = new RegionNode(15L, 1L, 1L, "49", "제주특별자치도", RegionType.PROVINCE);
    private static final RegionNode JEJU_CITY = new RegionNode(150L, 15L, 1L, "50110", "제주시", RegionType.DISTRICT);
    private static final Map<Long, RegionNode> REGIONS = Map.of(1L, KOREA, 15L, JEJU, 150L, JEJU_CITY);

    @Mock
    private RegionRepository regionRepository;

    @Mock
    private TravelRecordQuery travelRecordQuery;

    @Mock
    private RegionTree regionTree;

    private final LevelPolicy levelPolicy = LevelPolicy.standard();
    private final OperationTimer operationTimer = new OperationTimer(new SimpleMeterRegistry());
    private final MapSummaryCache mapSummaryCache = new MapSummaryCache(
            new MapSummaryCacheProperties(100, Duration.ofMinutes(10)),
            new SimpleMeterRegistry(),
            new DeploymentCacheControl(DeploymentCacheControl.Mode.NORMAL)
    );

    @Nested
    @DisplayName("Region 요약을 조회할 때")
    class GetSummaries {

        @Test
        @DisplayName("부모 ID가 없으면 루트 국가별 요약을 반환한다")
        void returnsRootCountrySummaries() {
            RegionMapSummaryService service = service();
            givenRegions();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of(count(1L, 3L)));

            List<RegionMapSummary> responses = service.getSummaries(MEMBER_ID, null, null);

            assertThat(responses).containsExactly(new RegionMapSummary(
                    1L, null, "KR", RegionType.COUNTRY, "대한민국", 3L, MapColorLevel.MEDIUM));
            verify(regionRepository, never()).existsById(anyLong());
        }

        @DisplayName("부모 ID가 있으면 직속 하위 Region 타입의 요약을 반환한다")
        @ParameterizedTest(name = "부모 {0}의 자식 타입은 {1}이다")
        @CsvSource({
                "1, PROVINCE, 15, 49, 제주특별자치도",
                "15, DISTRICT, 150, 50110, 제주시"
        })
        void returnsDirectChildSummaries(
                long parentRegionId,
                String regionType,
                long childRegionId,
                String regionCode,
                String name
        ) {
            RegionMapSummaryService service = service();
            givenRegions();
            when(regionRepository.existsById(parentRegionId)).thenReturn(true);
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of(count(150L, 1L)));

            List<RegionMapSummary> responses = service.getSummaries(MEMBER_ID, parentRegionId, null);

            assertThat(responses).containsExactly(new RegionMapSummary(
                    childRegionId,
                    parentRegionId,
                    regionCode,
                    RegionType.valueOf(regionType),
                    name,
                    1L,
                    MapColorLevel.LOW
            ));
        }

        @Test
        @DisplayName("부모 Region을 찾을 수 없으면 기록을 세지 않는다")
        void rejectsUnknownParentRegion() {
            RegionMapSummaryService service = service();
            when(regionRepository.existsById(999L)).thenReturn(false);

            assertThatThrownBy(() -> service.getSummaries(MEMBER_ID, 999L, null))
                    .isInstanceOfSatisfying(BusinessException.class, exception ->
                            assertThat(exception.getErrorCode()).isEqualTo(RegionErrorCode.REGION_NOT_FOUND));
            verify(travelRecordQuery, never()).countsByRegion(any(), any());
        }

        @Test
        @DisplayName("태그가 있으면 그 태그로 센다")
        void countsByTag() {
            RegionMapSummaryService service = service();
            givenRegions();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, 7L)).thenReturn(List.of(count(1L, 1L)));

            List<RegionMapSummary> responses = service.getSummaries(MEMBER_ID, null, 7L);

            assertThat(responses).singleElement().extracting(RegionMapSummary::recordCount).isEqualTo(1L);
            verify(travelRecordQuery).countsByRegion(MEMBER_ID, 7L);
        }

        @Test
        @DisplayName("다른 회원의 태그면 TAG_NOT_FOUND를 그대로 던진다")
        void rejectsTagOfOtherMember() {
            RegionMapSummaryService service = service();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, 7L))
                    .thenThrow(new BusinessException(TagErrorCode.TAG_NOT_FOUND));

            assertThatThrownBy(() -> service.getSummaries(MEMBER_ID, null, 7L))
                    .isInstanceOfSatisfying(BusinessException.class, exception ->
                            assertThat(exception.getErrorCode()).isEqualTo(TagErrorCode.TAG_NOT_FOUND));
        }
    }

    @Nested
    @DisplayName("모든 단계의 요약을 한 번에 조회할 때")
    class GetAllSummaries {

        @Test
        @DisplayName("국가·시도·시군구 요약에 부모 ID와 색상 단계를 붙여 반환한다")
        void returnsEveryLevelWithParentAndLevel() {
            RegionMapSummaryService service = service();
            givenRegions();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of(
                    count(150L, 1L),
                    count(15L, 2L),
                    count(1L, 3L)
            ));

            List<RegionMapSummary> responses = service.getAllSummaries(MEMBER_ID, null);

            assertThat(responses).containsExactly(
                    new RegionMapSummary(1L, null, "KR", RegionType.COUNTRY, "대한민국", 6L, MapColorLevel.HIGH),
                    new RegionMapSummary(15L, 1L, "49", RegionType.PROVINCE, "제주특별자치도", 3L,
                            MapColorLevel.MEDIUM),
                    new RegionMapSummary(150L, 15L, "50110", RegionType.DISTRICT, "제주시", 1L, MapColorLevel.LOW)
            );
        }

        @Test
        @DisplayName("기록이 없으면 빈 목록이다")
        void emptyWithoutRecords() {
            RegionMapSummaryService service = service();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of());
            when(regionTree.covering(anyCollection())).thenReturn(Map.of());

            assertThat(service.getAllSummaries(MEMBER_ID, null)).isEmpty();
        }

        @Test
        @DisplayName("태그가 있으면 그 태그로 센다")
        void countsByTag() {
            RegionMapSummaryService service = service();
            givenRegions();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, 7L)).thenReturn(List.of(count(1L, 1L)));

            List<RegionMapSummary> responses = service.getAllSummaries(MEMBER_ID, 7L);

            assertThat(responses).singleElement().extracting(RegionMapSummary::recordCount).isEqualTo(1L);
            verify(travelRecordQuery).countsByRegion(MEMBER_ID, 7L);
        }

        @Test
        @DisplayName("다른 회원의 태그면 TAG_NOT_FOUND를 그대로 던진다")
        void rejectsTagOfOtherMember() {
            RegionMapSummaryService service = service();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, 7L))
                    .thenThrow(new BusinessException(TagErrorCode.TAG_NOT_FOUND));

            assertThatThrownBy(() -> service.getAllSummaries(MEMBER_ID, 7L))
                    .isInstanceOfSatisfying(BusinessException.class, exception ->
                            assertThat(exception.getErrorCode()).isEqualTo(TagErrorCode.TAG_NOT_FOUND));
        }

        @Test
        @DisplayName("전체 조회는 루트 조회와 캐시를 섞지 않고, 회원 캐시를 비우면 다시 센다")
        void cachesSeparatelyFromRootsAndEvictsWithMember() {
            RegionMapSummaryService service = service();
            givenRegions();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of(count(15L, 3L)));

            service.getSummaries(MEMBER_ID, null, null);
            List<RegionMapSummary> all = service.getAllSummaries(MEMBER_ID, null);
            service.getAllSummaries(MEMBER_ID, null);
            mapSummaryCache.evictMember(MEMBER_ID);
            service.getAllSummaries(MEMBER_ID, null);

            assertThat(all).hasSize(2);
            verify(travelRecordQuery, times(3)).countsByRegion(MEMBER_ID, null);
        }
    }

    @Nested
    @DisplayName("캐시가 있을 때")
    class Cached {

        @Test
        @DisplayName("같은 회원이 같은 조건으로 다시 부르면 기록을 다시 세지 않는다")
        void secondCallSkipsCounting() {
            RegionMapSummaryService service = service();
            givenRegions();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of(count(1L, 3L)));

            List<RegionMapSummary> first = service.getSummaries(MEMBER_ID, null, null);
            List<RegionMapSummary> second = service.getSummaries(MEMBER_ID, null, null);

            assertThat(second).isEqualTo(first);
            verify(travelRecordQuery, times(1)).countsByRegion(MEMBER_ID, null);
        }

        @Test
        @DisplayName("회원 캐시를 비우면 다음 조회는 다시 센다")
        void evictedMemberReloads() {
            RegionMapSummaryService service = service();
            givenRegions();
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null))
                    .thenReturn(List.of(count(1L, 3L)))
                    .thenReturn(List.of(count(1L, 4L)));

            service.getSummaries(MEMBER_ID, null, null);
            mapSummaryCache.evictMember(MEMBER_ID);
            List<RegionMapSummary> reloaded = service.getSummaries(MEMBER_ID, null, null);

            assertThat(reloaded).singleElement().extracting(RegionMapSummary::recordCount).isEqualTo(4L);
            verify(travelRecordQuery, times(2)).countsByRegion(MEMBER_ID, null);
        }
    }

    /**
     * 예전 RegionMapSummaryRepositoryTest의 고르기·정렬 시나리오다. 세는 규칙은 RegionRollupTest가 본다.
     */
    @Nested
    @DisplayName("올려 센 결과를 고르고 정렬할 때")
    class SelectAndOrder {

        private final Map<Long, RegionNode> regions = new java.util.HashMap<>();
        private long nextId = 1000;

        @Test
        @DisplayName("부모 없이 고르면 기록이 있는 국가만 코드 순으로 주고 국가·시도·시군구 기록을 국가별로 합한다")
        void rootsAreCountriesWithRecordsInCodeOrder() {
            RegionNode firstCountry = country("X1");
            RegionNode emptyCountry = country("X2");
            RegionNode secondCountry = country("X3");
            RegionNode firstProvince = province(firstCountry, "X1-P1");
            RegionNode firstDistrict = district(firstProvince, "X1-D1");
            RegionNode secondDistrict = district(province(secondCountry, "X3-P1"), "X3-D1");
            givenCounts(count(secondDistrict.id(), 1L), count(firstCountry.id(), 1L),
                    count(firstProvince.id(), 1L), count(firstDistrict.id(), 1L));

            List<RegionMapSummary> roots = service().getSummaries(MEMBER_ID, null, null);

            assertThat(roots).extracting(RegionMapSummary::regionId, RegionMapSummary::recordCount)
                    .containsExactly(tuple(firstCountry.id(), 3L), tuple(secondCountry.id(), 1L));
            assertThat(roots).extracting(RegionMapSummary::regionId).doesNotContain(emptyCountry.id());
        }

        @Test
        @DisplayName("부모를 고르면 기록이 있는 직속 하위만 코드 순으로 주고, 다른 국가·손자 지역은 빼며 형제 시군구는 섞지 않는다")
        void childrenAreDirectChildrenWithRecordsInCodeOrder() {
            RegionNode country = country("Y1");
            RegionNode otherCountry = country("Y2");
            RegionNode firstProvince = province(country, "Y1-P1");
            RegionNode secondProvince = province(country, "Y1-P2");
            province(country, "Y1-P3");
            RegionNode firstDistrict = district(secondProvince, "Y1-D1");
            RegionNode secondDistrict = district(secondProvince, "Y1-D2");
            district(secondProvince, "Y1-D3");
            givenCounts(
                    count(district(firstProvince, "Y1-P1-D1").id(), 1L),
                    count(secondProvince.id(), 1L),
                    count(firstDistrict.id(), 2L),
                    count(secondDistrict.id(), 1L),
                    count(district(province(otherCountry, "Y2-P1"), "Y2-D1").id(), 1L));
            givenParentExists(country, secondProvince);
            RegionMapSummaryService service = service();

            assertThat(service.getSummaries(MEMBER_ID, country.id(), null))
                    .extracting(RegionMapSummary::regionId, RegionMapSummary::parentRegionId,
                            RegionMapSummary::recordCount)
                    .containsExactly(
                            tuple(firstProvince.id(), country.id(), 1L),
                            tuple(secondProvince.id(), country.id(), 4L));
            assertThat(service.getSummaries(MEMBER_ID, secondProvince.id(), null))
                    .extracting(RegionMapSummary::regionId, RegionMapSummary::recordCount)
                    .containsExactly(tuple(firstDistrict.id(), 2L), tuple(secondDistrict.id(), 1L));
        }

        @Test
        @DisplayName("말단 시군구를 부모로 고르면 빈 결과다")
        void districtHasNoChildren() {
            RegionNode district = district(province(country("Y1"), "Y1-P1"), "Y1-D1");
            givenCounts(count(district.id(), 1L));
            givenParentExists(district);

            assertThat(service().getSummaries(MEMBER_ID, district.id(), null)).isEmpty();
        }

        @Test
        @DisplayName("전체는 국가·시도·시군구 순서로, 같은 단계는 코드 순으로 부모 ID와 함께 준다")
        void allOrdersByLevelThenCode() {
            RegionNode country = country("Z1");
            RegionNode otherCountry = country("Z0");
            RegionNode directProvince = province(country, "Z1-P2");
            RegionNode province = province(country, "Z1-P1");
            RegionNode district = district(province, "Z1-P1-D2");
            RegionNode otherDistrict = district(province, "Z1-P1-D1");
            district(province, "Z1-P1-D3");
            givenCounts(count(country.id(), 1L), count(directProvince.id(), 1L), count(district.id(), 2L),
                    count(otherDistrict.id(), 1L), count(otherCountry.id(), 1L));

            assertThat(service().getAllSummaries(MEMBER_ID, null))
                    .extracting(RegionMapSummary::regionId, RegionMapSummary::parentRegionId,
                            RegionMapSummary::recordCount)
                    .containsExactly(
                            tuple(otherCountry.id(), null, 1L),
                            tuple(country.id(), null, 5L),
                            tuple(province.id(), country.id(), 3L),
                            tuple(directProvince.id(), country.id(), 1L),
                            tuple(otherDistrict.id(), province.id(), 1L),
                            tuple(district.id(), province.id(), 2L));
        }

        @Test
        @DisplayName("전체 결과는 루트부터 하위를 차례로 부른 결과와 같은 지역·수다")
        void allMatchesStepByStep() {
            RegionNode country = country("Y1");
            RegionNode otherCountry = country("Y2");
            RegionNode firstProvince = province(country, "Y1-P1");
            RegionNode secondProvince = province(country, "Y1-P2");
            givenCounts(
                    count(district(firstProvince, "Y1-P1-D1").id(), 1L),
                    count(secondProvince.id(), 1L),
                    count(district(secondProvince, "Y1-D1").id(), 2L),
                    count(district(secondProvince, "Y1-D2").id(), 1L),
                    count(district(province(otherCountry, "Y2-P1"), "Y2-D1").id(), 1L));
            org.mockito.Mockito.lenient().when(regionRepository.existsById(anyLong())).thenReturn(true);
            RegionMapSummaryService service = service();

            List<RegionMapSummary> stepByStep = new java.util.ArrayList<>(service.getSummaries(MEMBER_ID, null, null));
            for (int index = 0; index < stepByStep.size(); index++) {
                stepByStep.addAll(service.getSummaries(MEMBER_ID, stepByStep.get(index).regionId(), null));
            }

            assertThat(service.getAllSummaries(MEMBER_ID, null)).containsExactlyInAnyOrderElementsOf(stepByStep);
        }

        @Test
        @DisplayName("지역 계층에 없는 지역의 기록은 빼고 센다")
        void skipsRecordsOfUnknownRegion() {
            // 예전 쿼리는 region과 inner join해서 이런 기록을 뺐다.
            RegionNode country = country("KR");
            givenCounts(count(country.id(), 1L), count(999_999L, 5L));

            assertThat(service().getAllSummaries(MEMBER_ID, null))
                    .extracting(RegionMapSummary::regionId, RegionMapSummary::recordCount)
                    .containsExactly(tuple(country.id(), 1L));
        }

        private void givenCounts(RegionRecordCount... counts) {
            when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of(counts));
            when(regionTree.covering(anyCollection())).thenReturn(Map.copyOf(regions));
        }

        private void givenParentExists(RegionNode... parents) {
            for (RegionNode parent : parents) {
                when(regionRepository.existsById(parent.id())).thenReturn(true);
            }
        }

        private RegionNode country(String code) {
            return add(null, null, code, RegionType.COUNTRY);
        }

        private RegionNode province(RegionNode country, String code) {
            return add(country.id(), country.id(), code, RegionType.PROVINCE);
        }

        private RegionNode district(RegionNode province, String code) {
            return add(province.id(), province.rootId(), code, RegionType.DISTRICT);
        }

        private RegionNode add(Long parentId, Long rootId, String code, RegionType type) {
            RegionNode node = new RegionNode(nextId++, parentId, rootId, code, code + " 이름", type);
            regions.put(node.id(), node);
            return node;
        }
    }

    private void givenRegions() {
        when(regionTree.covering(anyCollection())).thenReturn(REGIONS);
    }

    private RegionMapSummaryService service() {
        return new RegionMapSummaryService(
                new RegionResolver(regionRepository),
                travelRecordQuery,
                regionTree,
                levelPolicy,
                operationTimer,
                mapSummaryCache
        );
    }

    private static RegionRecordCount count(Long regionId, long recordCount) {
        return new RegionRecordCount(regionId, recordCount);
    }
}
