package com.mapmory.backend.travelrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.mapmory.backend.travelrecord.domain.TravelRecord;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 같은 사진 키 묶음으로 다시 온 저장이 처음과 다른 내용을 담았는지 본다(#783). 다르면 WARN으로 남긴다.
 */
class ReplayMismatchedFieldsTest {

    private static final LocalDate START = LocalDate.of(2026, 8, 1);
    private static final LocalDate END = LocalDate.of(2026, 8, 3);

    private final TravelRecord saved = mock(TravelRecord.class);

    @BeforeEach
    void setUp() {
        given(saved.getTitle()).willReturn("도쿄 여행");
        given(saved.getContent()).willReturn("");
        given(saved.getStartDate()).willReturn(START);
        given(saved.getEndDate()).willReturn(END);
    }

    @Test
    void 같은_내용이면_다른_칸이_없다() {
        assertThat(TravelRecordService.mismatchedFields(command("도쿄 여행", null, START, END), saved)).isEmpty();
    }

    @Test
    void 저장할_때와_같은_기준으로_빈_값을_맞춰_본다() {
        given(saved.getTitle()).willReturn("");

        assertThat(TravelRecordService.mismatchedFields(command("  ", "", START, END), saved)).isEmpty();
    }

    @Test
    void 제목_내용_날짜가_다르면_그_칸_이름만_돌려준다() {
        assertThat(TravelRecordService.mismatchedFields(command("바꾼 제목", "새 내용", START.plusDays(1), null), saved))
                .containsExactly("title", "content", "startDate", "endDate");
    }

    private static TravelRecordCommand command(String title, String content, LocalDate start, LocalDate end) {
        return new TravelRecordCommand("JP", null, null, title, content, start, end,
                List.of("mapmory/travel-records/10/a.jpg"), List.of(), null, null, Map.of());
    }
}
