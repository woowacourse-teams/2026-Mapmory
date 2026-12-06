package com.mapmory.backend.travelrecord.api;

import java.time.LocalDate;
import java.util.List;

/**
 * 서명하기 전의 기록 하나. DB에서 읽은 값만 담고 사진은 키로 둔다. {@link TravelRecordQuery#sign}으로 {@link RecordView}가 된다.
 *
 * <p>서명(CloudFront RSA)은 DB가 필요 없는 계산이라, 트랜잭션 안에서는 이 값까지만 읽고 커넥션을 돌려준 뒤 서명한다(#802).
 *
 * @param endDate   종료일이 없는 기록(당일 여행)은 null이다
 * @param placeName 장소가 없거나 이름을 저장하지 않는 장소(Google)면 null이다
 * @param photos    sortOrder 순이다
 */
public record RecordSnapshot(
        Long id,
        Long memberId,
        String title,
        String content,
        LocalDate startDate,
        LocalDate endDate,
        String placeName,
        List<PhotoKeys> photos
) {

    /**
     * @param thumbnailObjectKey 썸네일이 아직 없으면 원본 키다
     * @param capturedDate       촬영일. 모르면 null이다
     */
    public record PhotoKeys(Long id, String objectKey, String thumbnailObjectKey, int sortOrder,
                            LocalDate capturedDate) {
    }
}
