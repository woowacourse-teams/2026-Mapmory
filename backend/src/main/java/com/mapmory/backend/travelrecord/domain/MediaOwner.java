package com.mapmory.backend.travelrecord.domain;

/**
 * 사진 키 하나가 붙어 있는 기록과 그 기록의 회원. 같은 사진 키 묶음으로 다시 온 저장을 알아보는 데 쓴다(#783).
 */
public record MediaOwner(Long travelRecordId, Long memberId) {
}
