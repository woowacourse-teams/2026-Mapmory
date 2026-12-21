package com.mapmory.backend.admin.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.member.api.AdminMemberSummary;
import com.mapmory.backend.member.api.AuthProvider;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 관리자 화면의 표시 이름 규칙. 기본 이름인지는 회원 컨텍스트가 정해 주고(defaultName), 관리자 화면은 그때 id를 보여 준다.
 */
@DisplayName("관리자 회원 표시 이름")
class AdminMemberDisplayNameTest {

    private static final long MEMBER_ID = 42L;

    @ParameterizedTest(name = "[{index}] 이름 \"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "회원12345", "회원01234"})
    @DisplayName("기본 이름이면 이름 대신 회원 id를 보여 준다")
    void showsIdForDefaultName(String name) {
        assertThat(AdminMemberService.displayName(summary(name, true))).isEqualTo("42");
    }

    @ParameterizedTest(name = "[{index}] 이름 \"{0}\"")
    @CsvSource({"회원1234", "회원123456", "김소현", "탈퇴한 회원"})
    @DisplayName("기본 이름이 아니면 이름을 그대로 보여 준다")
    void showsNameOtherwise(String name) {
        assertThat(AdminMemberService.displayName(summary(name, false))).isEqualTo(name);
    }

    private static AdminMemberSummary summary(String name, boolean defaultName) {
        return new AdminMemberSummary(MEMBER_ID, name, defaultName, AuthProvider.KAKAO, LocalDateTime.of(2026, 12, 20, 0, 0));
    }
}
