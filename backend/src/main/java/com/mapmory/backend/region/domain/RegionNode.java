package com.mapmory.backend.region.domain;

/**
 * 지역 계층에서 한 지역의 값. 엔티티 연관을 따라가지 않고 계층을 메모리에서 다룰 때 쓴다.
 *
 * @param parentId 바로 위 지역 ID. 국가는 null이다
 * @param rootId   국가 ID. 국가는 null이다
 */
public record RegionNode(
        Long id,
        Long parentId,
        Long rootId,
        String regionCode,
        String name,
        RegionType regionType
) {
}
