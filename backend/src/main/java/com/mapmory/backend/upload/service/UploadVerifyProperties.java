package com.mapmory.backend.upload.service;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 기록 저장 때 사진이 저장소에 있는지 확인(HEAD)하는 방식. (ADR 0018)
 *
 * concurrency는 저장 요청 하나가 동시에 확인하는 사진 수다. 1이면 예전처럼 한 장씩 차례로 확인한다.
 * maxInFlight는 서버 전체에서 동시에 보내는 확인 수의 상한이다. S3 연결 풀(SDK 기본 50)을
 * 사진 정리 배치·공유 영상 업로드와 같이 쓰므로, 사진 확인이 풀을 다 차지하지 않게 한다.
 * timeout은 사진 전체를 확인하는 한도다. 넘으면 기록을 저장하지 않고 503으로 끝낸다.
 * 앱 타임아웃보다 짧아야 "앱에는 실패로 보이는데 기록은 저장됨"이 생기지 않는다. (#480)
 */
@Validated
@ConfigurationProperties(prefix = "upload.verify")
public record UploadVerifyProperties(
        @Positive int concurrency,
        @Positive int maxInFlight,
        @NotNull @DurationMin(millis = 1) Duration timeout
) {
}
