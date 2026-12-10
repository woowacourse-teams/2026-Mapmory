package com.mapmory.backend.upload.service.port;

import java.time.Instant;
import java.util.List;

/**
 * 앱이 원본 사진을 올리는 경로의 객체를 한 쪽씩 나열하는 포트. (#186)
 *
 * <p>서버는 업로드 URL을 발급할 때 키를 적지 않는다. 그래서 기록에 한 번도 붙지 않은 업로드는 저장소를 나열해야만 찾을 수 있다.
 * 원본 경로만 읽는다. 썸네일(derived/)과 다른 팀의 경로는 나열하지 않는다(ADR 0029).
 */
public interface UploadedObjectLister {

    /**
     * @param continuationToken 첫 쪽이면 null, 다음 쪽이면 앞 쪽의 {@link StoredObjectPage#nextContinuationToken()}
     */
    StoredObjectPage list(String continuationToken);

    record StoredObject(String key, Instant lastModified) {
    }

    /**
     * @param nextContinuationToken 마지막 쪽이면 null
     */
    record StoredObjectPage(List<StoredObject> objects, String nextContinuationToken) {

        public StoredObjectPage {
            objects = List.copyOf(objects);
        }
    }
}
