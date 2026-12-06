package com.mapmory.backend.travelrecord.api;

/**
 * 내 기록인지 확인한 결과. 앨범 열기와 담기에서 쓴다.
 *
 * <p>사진 주소는 담지 않는다. 확인은 그룹 잠금 아래 쓰기 트랜잭션에서 하므로 쓰지 않는 서명을 하지 않는다(#802).
 */
public record OwnedRecord(
        Long id,
        Long memberId,
        String title,
        Long regionId,
        int photoCount
) {
}
