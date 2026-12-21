package com.mapmory.backend.mapsummary.domain;

/**
 * 올려 세기에 필요한 지역 계층. 지역 컨텍스트의 타입을 domain에 들이지 않으려고 둔다.
 */
public interface RegionHierarchy {

    /**
     * 바로 위 지역 ID. 국가는 null이다.
     */
    Long parentOf(Long regionId);

    /**
     * 국가 ID. 국가는 null이다.
     */
    Long rootOf(Long regionId);
}
