package com.mapmory.backend.upload.api;

import java.util.List;

/**
 * 앱이 올렸다고 한 사진이 저장소에 정말 있는지 확인하는 창구. 기록 저장 전에 부른다.
 *
 * <p>이 회원에게 발급한 경로의 키가 아니거나 저장소에 없으면 {@code MEDIA_NOT_UPLOADED}, 저장소 확인이 한도 안에 끝나지 않으면
 * {@code STORAGE_UNAVAILABLE}로 끝난다. 저장소를 부르는 외부 호출이므로 DB 트랜잭션 밖에서 부른다.
 */
public interface UploadVerifier {

    void verifyAllUploaded(Long memberId, List<String> objectKeys);
}
