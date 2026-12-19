package com.mapmory.backend.travelrecord.api;

/**
 * 한 회원이 한 지역에 저장한 기록 수. 기록에 저장된 지역 그대로 세고, 위 지역으로 올려 세지 않는다.
 */
public record RegionRecordCount(Long regionId, long recordCount) {
}
