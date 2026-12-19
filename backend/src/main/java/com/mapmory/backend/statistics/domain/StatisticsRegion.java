package com.mapmory.backend.statistics.domain;

/**
 * 통계 계산에 필요한 지역 하나. 지역 컨텍스트의 타입을 domain에 들이지 않으려고 값으로 받는다.
 *
 * @param parentId 바로 위 지역 ID. 국가는 null이다
 * @param rootId   국가 ID. 국가는 null이다
 */
public record StatisticsRegion(Long id, Long parentId, Long rootId, String code, Level level) {

    public enum Level {
        COUNTRY,
        PROVINCE,
        DISTRICT
    }
}
