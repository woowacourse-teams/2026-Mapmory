package com.mapmory.backend.upload.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.upload.domain.UploadFileType;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class S3ObjectKeyGeneratorTest {

    private static final String UUID_PATTERN =
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @ParameterizedTest
    @CsvSource({
            "JPEG, jpg",
            "PNG, png",
            "WEBP, webp",
            "HEIC, heic"
    })
    void 회원과_검증된_파일_형식으로_Object_Key를_생성한다(
            UploadFileType fileType,
            String extension
    ) {
        String objectKey = objectKeyGenerator("mapmory").generate(10L, fileType);

        assertThat(objectKey).matches("mapmory/travel-records/10/" + UUID_PATTERN + "\\." + extension);
    }

    /**
     * 운영자가 콘솔의 경로 표기를 그대로 옮겨 적을 수 있으므로 앞뒤 슬래시를 허용한다.
     */
    @ParameterizedTest
    @ValueSource(strings = {"mapmory", "/mapmory", "mapmory/", "/mapmory/", " mapmory "})
    void prefix의_앞뒤_슬래시와_공백은_무시한다(String keyPrefix) {
        String objectKey = objectKeyGenerator(keyPrefix).generate(10L, UploadFileType.JPEG);

        assertThat(objectKey).matches("mapmory/travel-records/10/" + UUID_PATTERN + "\\.jpg");
    }

    @Test
    void 여러_단계의_prefix도_그대로_붙인다() {
        String objectKey = objectKeyGenerator("mapmory/dev").generate(10L, UploadFileType.JPEG);

        assertThat(objectKey).matches("mapmory/dev/travel-records/10/" + UUID_PATTERN + "\\.jpg");
    }

    @Test
    void 발급한_키는_어느_회원의_것이든_발급한_형식으로_본다() {
        S3ObjectKeyGenerator generator = objectKeyGenerator("mapmory");

        assertThat(generator.isIssued(generator.generate(10L, UploadFileType.HEIC))).isTrue();
    }

    // 대조 배치는 이 형식의 키만 정리 큐에 넣는다. 썸네일, 다른 팀 경로, 접두사를 붙이기 전의 옛 키는 건드리지 않는다.
    @ParameterizedTest
    @ValueSource(strings = {
            "mapmory/derived/thumb/10/a.webp",
            "other-team/travel-records/10/a.jpg",
            "mapmory/travel-records/a.jpg",
            "mapmory/travel-records/10/",
            "mapmory/travel-records/10/nested/a.jpg",
            "mapmory/travel-records/10/../a.jpg",
            "mapmory/travel-records/abc/a.jpg",
            "travel-records/10/a.jpg"
    })
    void 발급한_형식이_아닌_키는_발급한_키로_보지_않는다(String objectKey) {
        assertThat(objectKeyGenerator("mapmory").isIssued(objectKey)).isFalse();
    }

    private S3ObjectKeyGenerator objectKeyGenerator(String keyPrefix) {
        return new S3ObjectKeyGenerator(
                new S3StorageProperties("mapmory-test", "ap-northeast-2", keyPrefix, Duration.ofMinutes(5), null));
    }
}
