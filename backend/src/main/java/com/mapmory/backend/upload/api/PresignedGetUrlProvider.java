package com.mapmory.backend.upload.api;

/**
 * 일정 시간만 열리는 조회 URL을 서명하는 창구. 사진 보기(여행 기록)와 공유 영상 다운로드가 쓴다.
 *
 * <p>업로드(PUT) URL 서명은 upload 안에서만 쓰므로 이 창구에 열지 않는다. 유효시간은 구현이 정하고 결과에 담는다.
 */
public interface PresignedGetUrlProvider {

    PresignedRequest createPresignedGetUrl(String objectKey);
}
