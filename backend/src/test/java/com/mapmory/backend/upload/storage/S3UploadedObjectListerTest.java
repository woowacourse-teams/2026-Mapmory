package com.mapmory.backend.upload.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObject;
import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObjectPage;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

class S3UploadedObjectListerTest {

    private static final Duration LIST_ATTEMPT = Duration.ofSeconds(10);
    private static final Duration LIST_TOTAL = Duration.ofSeconds(30);

    private final S3Client s3Client = mock(S3Client.class);
    private final S3UploadedObjectLister lister = new S3UploadedObjectLister(s3Client, new S3StorageProperties(
            "bucket", "ap-northeast-2", "mapmory", Duration.ofMinutes(5), new S3StorageProperties.Client(
            Duration.ofSeconds(1), Duration.ofSeconds(3), 3,
            Duration.ofSeconds(10), Duration.ofSeconds(30), LIST_ATTEMPT, LIST_TOTAL)));

    // 썸네일(derived/)과 다른 팀 경로는 읽지 않는다(ADR 0029).
    @Test
    void 원본_업로드_경로만_1000개씩_읽는다() {
        when(s3Client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(ListObjectsV2Response.builder().build());

        lister.list(null);

        ListObjectsV2Request request = captured();
        assertThat(request.bucket()).isEqualTo("bucket");
        assertThat(request.prefix()).isEqualTo("mapmory/travel-records/");
        assertThat(request.maxKeys()).isEqualTo(1000);
        assertThat(request.continuationToken()).isNull();
        assertThat(request.overrideConfiguration().orElseThrow().apiCallAttemptTimeout()).contains(LIST_ATTEMPT);
        assertThat(request.overrideConfiguration().orElseThrow().apiCallTimeout()).contains(LIST_TOTAL);
    }

    @Test
    void 이어_읽을_쪽이_있으면_토큰을_돌려주고_받은_토큰으로_다음_쪽을_읽는다() {
        Instant modified = Instant.parse("2026-12-01T00:00:00Z");
        when(s3Client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(ListObjectsV2Response.builder()
                .contents(S3Object.builder().key("mapmory/travel-records/1/a.jpg").lastModified(modified).build())
                .isTruncated(true)
                .nextContinuationToken("token-2")
                .build());

        StoredObjectPage page = lister.list("token-1");

        assertThat(captured().continuationToken()).isEqualTo("token-1");
        assertThat(page.objects()).containsExactly(new StoredObject("mapmory/travel-records/1/a.jpg", modified));
        assertThat(page.nextContinuationToken()).isEqualTo("token-2");
    }

    @Test
    void 마지막_쪽이면_토큰이_없다() {
        when(s3Client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(ListObjectsV2Response.builder()
                .isTruncated(false)
                .build());

        assertThat(lister.list(null).nextContinuationToken()).isNull();
    }

    private ListObjectsV2Request captured() {
        ArgumentCaptor<ListObjectsV2Request> captor = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        verify(s3Client).listObjectsV2(captor.capture());
        return captor.getValue();
    }
}
