package com.mapmory.backend.travelrecord.api;

import java.time.LocalDateTime;

/**
 * 관리자 회원 상세의 기록 한 줄. 만든 시각과 사진 수만 담는다.
 */
public record RecordDetail(Long recordId, LocalDateTime createdAt, long photoCount) {
}
