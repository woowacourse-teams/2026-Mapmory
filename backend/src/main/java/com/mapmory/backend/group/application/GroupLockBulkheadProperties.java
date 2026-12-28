package com.mapmory.backend.group.application;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.validation.annotation.Validated;

/**
 * 그룹 행을 잠그는 사용자 요청의 줄(문서 24, ADR 0037).
 *
 * <p>perGroup: 한 그룹에서 동시에 잠금까지 가는 요청 수. 그룹은 잠금 때문에 어차피 한 번에 하나씩 처리되므로 늘려도 빨라지지 않는다.
 * 하나가 처리되는 동안 다음 몇 개가 준비돼 있으면 된다.
 * <br>total: 모든 그룹을 합쳐 잠금까지 가는 요청 수. 풀(10개) 중 나머지는 다른 API에 남긴다.
 * <br>wait: 커넥션 없이 메모리 줄에서 기다리는 한도. 12/21 내부 서버에서 같은 앨범 30개 동시 담기의 마지막 사람이 약 1초였다.
 * 그보다 넉넉하되, 요청 한 번(줄 + 커넥션 대기 1초 + 잠금 대기 1초)이 Android 응답 대기 10초 안에서 재시도할 여유를 남긴다.
 */
@Validated
@ConfigurationProperties(prefix = "group.lock-bulkhead")
public record GroupLockBulkheadProperties(
        @Positive int perGroup,
        @Positive int total,
        // wait는 Object.wait()와 겹쳐 레코드 이름으로 못 쓴다. 설정 키는 wait 그대로 둔다.
        @NotNull @DurationMin(millis = 1) @Name("wait") Duration waitLimit
) {
}
