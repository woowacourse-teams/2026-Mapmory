package com.mapmory.backend.upload.storage;

import com.mapmory.backend.upload.domain.UploadFileType;
import com.mapmory.backend.upload.service.port.ObjectKeyGenerator;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 업로드 객체의 키를 만든다.
 *
 * 형식: {keyPrefix}/travel-records/{memberId}/{UUID}.{ext}
 *
 * 회원별로 묶여 있어 회원 단위 정리가 가능하고, 파일명이 UUID라 다른 사용자가 추측할 수 없다.
 * keyPrefix는 공용 버킷에서 우리 객체를 한 곳에 모으기 위한 값이다.
 */
@Component
public class S3ObjectKeyGenerator implements ObjectKeyGenerator {

    private final String travelRecordsDirectory;

    public S3ObjectKeyGenerator(S3StorageProperties properties) {
        this.travelRecordsDirectory = properties.travelRecordsDirectory();
    }

    @Override
    public String generate(Long memberId, UploadFileType fileType) {
        return travelRecordsDirectory + "%d/%s.%s".formatted(
                memberId,
                UUID.randomUUID(),
                fileType.canonicalExtension()
        );
    }

    /**
     * 회원 경로 바로 아래의 파일 이름이어야 한다. 그 아래에 다시 경로가 있으면("../" 포함) 받지 않는다.
     */
    @Override
    public boolean isIssuedTo(Long memberId, String objectKey) {
        String memberDirectory = travelRecordsDirectory + memberId + "/";
        if (objectKey == null || !objectKey.startsWith(memberDirectory)) {
            return false;
        }
        String fileName = objectKey.substring(memberDirectory.length());
        return !fileName.isEmpty() && !fileName.contains("/");
    }

    /**
     * 회원 번호 경로 바로 아래의 파일 이름이어야 한다. 썸네일(derived/), 접두사 밖, 접두사를 붙이기 전의 옛 키는 아니다.
     */
    @Override
    public boolean isIssued(String objectKey) {
        if (objectKey == null || !objectKey.startsWith(travelRecordsDirectory)) {
            return false;
        }
        String rest = objectKey.substring(travelRecordsDirectory.length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || !rest.substring(0, slash).chars().allMatch(Character::isDigit)) {
            return false;
        }
        String fileName = rest.substring(slash + 1);
        return !fileName.isEmpty() && !fileName.contains("/") && !fileName.contains("..");
    }

}
