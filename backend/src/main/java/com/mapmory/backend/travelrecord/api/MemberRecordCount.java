package com.mapmory.backend.travelrecord.api;

/**
 * 회원 한 명의 기록 수. 관리자 회원 목록에서 쓴다.
 */
public record MemberRecordCount(Long memberId, long recordCount) {
}
