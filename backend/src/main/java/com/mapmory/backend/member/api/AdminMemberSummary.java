package com.mapmory.backend.member.api;

import java.time.LocalDateTime;

/**
 * 관리자 화면에 보이는 회원 한 명.
 *
 * @param name        소셜 제공자가 준 이름(없으면 기본 이름). 닉네임이 아니다
 * @param defaultName 이름이 비었거나 기본 이름(예: 회원58213) 형식이면 true다. 판단은 회원 컨텍스트가 한다
 * @param createdAt   가입 시각(UTC)
 */
public record AdminMemberSummary(
        Long id,
        String name,
        boolean defaultName,
        AuthProvider provider,
        LocalDateTime createdAt
) {
}
