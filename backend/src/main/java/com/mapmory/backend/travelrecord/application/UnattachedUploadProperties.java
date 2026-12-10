package com.mapmory.backend.travelrecord.application;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 기록에 한 번도 붙지 않은 업로드를 찾아 정리 큐에 넣는 대조 배치의 설정. (#186, ADR 0018)
 *
 * @param enabled        끄면 대조하지 않는다
 * @param dryRun         후보 수와 예시 키만 로그로 남기고 큐에 넣지 않는다
 * @param gracePeriod    올린 지 이만큼 지난 객체만 후보로 본다. 업로드 URL 유효시간(5분)과 앱의 저장 재시도보다 충분히 길어야 한다.
 *                       잘못 적어도 방금 올린 사진이 지워지지 않게 하루보다 짧으면 기동이 실패한다
 * @param maxKeysPerRun  한 번 실행에 큐에 넣는 키 수의 상한. 남은 키는 다음 날 이어서 넣는다
 */
@Validated
@ConfigurationProperties(prefix = "media.unattached-upload")
public record UnattachedUploadProperties(
        boolean enabled,
        boolean dryRun,
        @NotNull @DurationMin(days = 1) Duration gracePeriod,
        @Positive int maxKeysPerRun
) {
}
