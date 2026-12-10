package com.mapmory.backend.upload.storage;

import com.mapmory.backend.upload.service.port.UploadedObjectLister;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;

/**
 * {@code {keyPrefix}/travel-records/} 아래를 ListObjectsV2로 1000개씩 나열한다.
 *
 * <p>현재 버전만 나온다. 버전 관리가 켜진 버킷에서 삭제 마커가 현재 버전인 키는 이미 지운 것으로 보고 나열하지 않는다.
 * 권한은 ADR 0018의 우리 경로 {@code s3:ListBucket}으로 충분하다. 한 쪽이 1000개라 삭제와 같은 호출 한도를 쓴다.
 */
@Component
public class S3UploadedObjectLister implements UploadedObjectLister {

    private static final int PAGE_SIZE = 1000;

    private final S3Client s3Client;
    private final String bucket;
    private final String travelRecordsDirectory;
    private final S3StorageProperties.Client client;

    public S3UploadedObjectLister(S3Client s3Client, S3StorageProperties properties) {
        this.s3Client = s3Client;
        this.bucket = properties.bucket();
        this.travelRecordsDirectory = properties.travelRecordsDirectory();
        this.client = properties.client();
    }

    @Override
    public StoredObjectPage list(String continuationToken) {
        ListObjectsV2Response response = s3Client.listObjectsV2(ListObjectsV2Request.builder()
                .bucket(bucket)
                .prefix(travelRecordsDirectory)
                .maxKeys(PAGE_SIZE)
                .continuationToken(continuationToken)
                .overrideConfiguration(override -> override
                        .apiCallAttemptTimeout(client.deleteAttemptTimeout())
                        .apiCallTimeout(client.deleteTotalTimeout()))
                .build());
        String next = Boolean.TRUE.equals(response.isTruncated()) ? response.nextContinuationToken() : null;
        return new StoredObjectPage(
                response.contents().stream()
                        .map(object -> new StoredObject(object.key(), object.lastModified()))
                        .toList(),
                next);
    }
}
