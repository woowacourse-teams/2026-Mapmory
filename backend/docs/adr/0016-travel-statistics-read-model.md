# ADR 0016. 여행 통계 읽기 모델과 지역 집계 단계

- 상태: 채택
- 날짜: 2026-08-31
- 관련: ADR 0008, ADR 0009, `TravelStatisticsCalculator` (2026-12-19 보완)

---

## 문제

마이페이지에서 전체 여행 기록 수, 첨부 미디어 수, 방문 국가와 국내 방문 지역, 자주 기록한
지역을 한 번에 보여줄 필요가 있다. 이 값은 모두 `travel_record`, `record_media`, `region`의
파생 값이므로 별도 통계 엔티티에 저장하면 기록 생성·수정·삭제와 통계 값 사이의 정합성을 추가로
관리해야 한다.

현재 여행 기록의 지역 정밀도는 국가에 따라 다르다.

- 대한민국 기록은 `DISTRICT` Region에 저장한다.
- 해외 기록은 MVP에서 `COUNTRY` Region에 저장한다.

따라서 인기 지역을 하나의 목록으로 반환하려면 대한민국과 해외에 서로 다른 표시 단계를 적용해야
한다. 이 비대칭을 숨기면 나중에 해외 `PROVINCE`·`DISTRICT` 저장을 지원할 때 같은 필드의 의미가
조용히 달라질 수 있다.

## 결정

### API와 읽기 모델

- `GET /api/v1/travel-records/statistics`에서 인증된 현재 회원의 전체 기간 통계를 반환한다.
- 성공 응답은 기존 API와 같이 `data`로 감싼다.
- 통계는 별도 엔티티나 테이블로 저장하지 않고 원본 테이블을 실시간 집계하는 읽기 모델로 구현한다.
- 집계와 응답 조합은 최상위 `statistics` 패키지에 둔다. 집계 규칙은 `statistics/domain`, 원본 값은 여행 기록 창구에서 받는다(2026-12-19 보완).
- Service는 HTTP 응답 DTO가 아닌 `TravelStatistics` 읽기 모델을 반환하고, Controller가 이를
  `TravelStatisticsResponse`로 변환한다.

### 필드별 집계 규칙

| 필드 | 규칙 |
| --- | --- |
| `recordCount` | 현재 회원의 `travel_record` 행 수 |
| `mediaCount` | 현재 회원의 여행 기록에 연결된 `record_media` 행 수 |
| `visitedCountryCount` | 기록 Region 자신 또는 `root_id`가 가리키는 `COUNTRY`의 고유 코드 개수 |
| `visitedKoreaDistrictCount` | 국가 루트 코드가 `KR`이고 기록 Region 타입이 `DISTRICT`인 Region의 고유 개수 |
| `visitedCountryCodes` | 방문 국가의 `region_code` 목록. 코드 오름차순이며 개수는 `visitedCountryCount`와 같다 |
| `topRegions` | 현재 지역 표시 단계로 올려 집계한 기록 수 상위 3개 |

`topRegions`의 현재 표시 단계는 다음과 같다.

- 대한민국 `DISTRICT` 기록은 직속 부모 `PROVINCE`로 올려 집계한다.
- 대한민국 `PROVINCE` 직접 기록이 남아 있으면 해당 `PROVINCE`에 집계한다.
- 해외 기록은 국가 루트 `COUNTRY`로 집계한다.
- `recordCount DESC, regionId ASC`로 정렬해 동률 결과를 결정적으로 만든다.
- 각 항목은 이름만 반환하지 않고 `regionId`, `code`, `regionType`을 함께 반환한다.

기록이 없는 회원에게는 오류 대신 숫자 `0`과 빈 배열을 반환한다.

요약 쿼리는 `record_media`를 주 집계에 직접 조인하지 않는다. 한 기록에 미디어가 여러 개면 조인
결과가 증폭되어 다른 카운트에도 `DISTINCT`가 필요해지기 때문이다. 기록·방문 지역은 회원의
`travel_record` 집합에서 한 번 집계하고, 미디어 수만 인덱스 조회가 가능한 스칼라 서브쿼리에서
계산한다. 방문 국가 코드 목록과 상위 지역은 반환 형태와 정렬 기준이 달라 별도 쿼리로 조회한다.
`visitedCountryCount`는 이미 중복 제거된 `visitedCountryCodes`의 크기로 계산해 같은 국가 집계를 두 번
수행하지 않고 두 필드가 항상 일치하도록 한다.

## 해외 지역 확장 시 재검토

현재 `topRegions`는 대한민국의 시·도와 해외 국가를 같은 목록에서 비교한다. 이는 해외 기록이 국가
단위뿐인 MVP를 위한 의도적인 임시 규칙이며 모든 국가에 일반화된 통계 모델이 아니다.

해외 `PROVINCE` 또는 `DISTRICT` 저장을 허용하는 작업을 시작할 때 다음 항목을 함께 재검토한다.

1. 모든 국가를 동일한 Region 단계에서 비교할지, `topCountries`와 국가별 `topSubregions`로 분리할지
   결정한다.
2. 대한민국 전용 `visitedKoreaDistrictCount`를 국가별 하위 지역 통계 구조로 대체할지 결정한다.
3. 기존 필드의 의미가 달라지면 응답을 조용히 변경하지 않고 새 필드 또는 API 버전을 사용한다.
4. 국가별 행정 단계 차이를 `region_code` 접두사로 추론하지 않고 `region_type`, `parent_id`,
   `root_id`와 별도 국가별 정책으로 처리한다.
5. 외국 도시 이름을 인기 지역에 노출하려면 먼저 해당 도시를 Region으로 저장하는 쓰기 계약과
   데이터 마이그레이션을 설계한다.

이 재검토가 끝나기 전에는 해외 하위 Region 데이터가 존재하더라도 현재 통계에서는 국가 루트로
올려 집계한다.

## 테스트 범위

- Controller MVC 테스트로 인증과 JSON 계약을 검증한다.
- Service 단위 테스트로 Projection을 응답 DTO로 변환하는 흐름을 검증한다.
- Repository 쿼리는 MySQL Testcontainers에서 다른 회원 제외, 중복 제거, 국내·해외 표시 단계와
  상위 3개 정렬을 검증한다.

## 결과

- 기록 변경과 통계가 별도 동기화 작업 없이 즉시 일치한다.
- 현재 국내 상세·해외 국가 단위 저장 정책에서 마이페이지가 필요한 통계를 한 번에 조회한다.
- 대한민국 중심의 임시 집계 규칙과 해외 지역 확장 시의 변경 조건이 명시적으로 남는다.
- 데이터가 커져 실시간 집계가 목표 응답 시간을 만족하지 못하면 실행 계획과 운영 메트릭을 근거로
  인덱스 또는 사전 집계 읽기 모델을 별도 ADR에서 결정한다.

## 보완: 통계를 여행 기록 창구로 읽는다 (2026-12-19)

통계는 회고 컨텍스트인데, `TravelStatisticsRepository`가 `Repository<TravelRecord, Long>`으로 `travel_record`·`record_media`·`region`을 네이티브 쿼리 3개(요약, 방문 국가 코드, 상위 지역)로 직접 읽었다. 서비스는 `Member` 엔티티를 받았다. 지도 요약(ADR 0009 2026-12-19 보완)과 같은 방식으로 경계 규칙(남의 테이블은 창구로만 읽고, 회원은 ID로만 받는다)에 맞춘다. 응답 값·순서·캐시 동작은 바꾸지 않는다.

- 원본 값은 여행 기록 창구 두 개로 받는다.
  - 지역별 기록 수: 지도 요약이 쓰는 `TravelRecordQuery.countsByRegion(memberId, null)`을 그대로 쓴다.
  - 사진 수: `TravelRecordQuery.countMedia(memberId)`를 더한다. `record_media`와 `travel_record`를 조인한 `COUNT` 한 번이다. 예전 사진 수 서브쿼리처럼 지역과 관계없이 센다.
- 위 "필드별 집계 규칙"과 상위 지역 묶기는 `statistics/domain/TravelStatisticsCalculator`가 메모리에서 계산한다. 규칙은 그대로다.
  - 기록의 국가는 `root`, 없으면 자기 자신이다. 방문 국가 코드는 중복 없이 코드 순이다.
  - 국내 시군구 수는 국가가 대한민국인 `DISTRICT` 저장 지역의 개수다.
  - 상위 지역은 국내 시군구는 시·도로, 국내 시·도는 자기로, 그 밖은 국가로 묶고 수 내림차순 → ID 오름차순으로 3개까지다.
  - 계층에 없는 지역이나 국가의 기록은 모든 값에서 빼고, 묶을 지역만 없으면 상위 지역에서만 뺀다. 예전 쿼리가 region과 inner join해서 뺀 것과 같다.
  - domain은 다른 컨텍스트 타입을 import하지 않는다. 지역 정보는 `StatisticsRegion` 값으로 받고, 대한민국 코드는 application이 `Region.KOREA`로 넘긴다.
- 지역 계층은 지도 요약과 같은 `region/application/RegionTree`를 쓴다.
- 트랜잭션: 지역별 기록 수와 사진 수는 지금처럼 읽기 전용 트랜잭션 하나에서 읽어 같은 스냅샷으로 맞춘다(창구의 `@Transactional(readOnly)`가 합류한다). 지역 계층과 계산은 트랜잭션이 끝난 뒤에 한다. 지역은 배포 마이그레이션으로만 바뀌는 기준 데이터라 기록과 같은 스냅샷일 필요가 없고, 그만큼 커넥션을 일찍 돌려준다.
- `TravelStatisticsRepository`와 프로젝션 두 개는 지웠다.

측정(M2, Testcontainers MySQL 8.4, 마이그레이션의 실제 지역 496개, 기록마다 사진 3장, 워밍업 10회 뒤 30회 중앙값, 두 방식의 `TravelStatistics` 전체 값이 같은지 assert 통과, 두 번 실행):

| 기록 / 지역 | 예전 쿼리 3개 | 새 방식(쿼리 2개 + 메모리 계산) | 그중 쿼리만 |
|---|---|---|---|
| 5,000건 / 300곳 | 20.6~22.3ms | 8.7~9.7ms | 8.3~8.6ms |
| 100건 / 20곳 | 3.8~4.2ms | 1.1~1.3ms | 1.0~1.2ms |

지역 표 한 번 읽기는 3.7~5.7ms로, 서버가 뜬 뒤 처음 한 번 든다. 캐시 미스일 때 빨라지지만 이 변경의 이유는 경계다.

테스트 범위가 바뀐다.

- 위 "테스트 범위"의 Repository 쿼리 검증 시나리오(다른 회원 제외, 중복 제거, 국내·해외 단계, 상위 3개 정렬)는 `TravelStatisticsCalculatorTest`로 옮겨 스프링 없이 확인한다. 다른 회원 제외는 창구 쿼리 테스트가 맡는다.
- DB는 `RecordMediaCountRepositoryTest`(회원 것만, 사진 없는 기록, 기록 없는 회원)와 지도 요약의 `RegionRecordCountRepositoryTest`가 맡는다.
- 서비스 테스트는 두 창구 호출이 한 트랜잭션 안에 있고 지역 계층은 그 뒤에 읽는지를 호출 순서로 확인한다.
- 인수 테스트의 "첫 조회는 통계 쿼리 3개" 단언은 "첫 조회는 DB에서 읽는다"로 바꿨다. 지역 계층을 처음 읽는 조회에는 지역 표 쿼리가 하나 더 붙어 개수가 실행 순서에 따라 달라지기 때문이다. 다시 부르면 SQL이 0개인지는 그대로 본다.
