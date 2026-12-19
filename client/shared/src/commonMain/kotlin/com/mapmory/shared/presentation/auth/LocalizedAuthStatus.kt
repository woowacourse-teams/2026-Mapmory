package com.mapmory.shared.presentation.auth

import androidx.compose.runtime.Composable
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun localizedAuthStatus(message: String?): String? {
    val resource = when (message) {
        "로그아웃을 마무리하지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요." -> Res.string.auth_status_signout_pending
        "로그아웃을 준비하지 못했어요. 다시 시도해 주세요." -> Res.string.auth_status_signout_failed
        "탈퇴를 완료하지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요." -> Res.string.auth_status_withdrawal_failed
        "Apple 재인증을 사용할 수 없어요. 다시 시도해 주세요." -> Res.string.auth_status_apple_unavailable
        "Apple 재인증을 완료하지 못했어요. 다시 시도해 주세요." -> Res.string.auth_status_apple_incomplete
        "Apple 재인증을 시작하지 못했어요. 다시 시도해 주세요." -> Res.string.auth_status_apple_start_failed
        "인증 토큰을 받지 못했어요. 카카오 OpenID Connect 설정을 확인해 주세요." -> Res.string.auth_status_missing_token
        "로그인 화면을 열지 못했어요. 다시 시도해 주세요." -> Res.string.auth_status_open_failed
        "현재 계정과 같은 로그인 방식을 확인할 수 없어요.",
        "현재 계정과 같은 로그인 방식인지 확인할 수 없어요.",
        -> Res.string.auth_status_provider_mismatch
        "인증 정보를 확인하지 못했어요. 다시 시도해 주세요.",
        "로그인 정보를 확인해 주세요.",
        -> Res.string.auth_status_verification_failed
        "현재 계정을 확인하지 못했어요. 요청한 작업은 실행하지 않았습니다." -> Res.string.auth_status_account_unconfirmed
        "기존 계정 정보를 확인할 수 없어 안전하게 다시 로그인할 수 없어요." -> Res.string.auth_status_recovery_original_unknown
        "다른 계정일 수 있어 로그인을 완료하지 않았어요." -> Res.string.auth_status_recovery_account_unverified
        "현재 계정과 다른 계정으로 확인되어 전환하지 않았어요." -> Res.string.auth_status_recovery_wrong_account
        "인증 정보를 확인하지 못했어요. 로그인 버튼을 눌러 다시 인증해 주세요." -> Res.string.auth_status_sign_in_again
        "요청이 많아요. 잠시 후 다시 시도해 주세요." -> Res.string.auth_status_rate_limited
        "기존 세션을 복구하지 못했어요. 로그인 버튼을 누르면 계정으로 다시 로그인할 수 있어요." -> Res.string.auth_status_session_recovery_failed
        "로그인은 확인했지만 기기에 저장하지 못했어요. 앱을 닫지 말고 결과 확인을 다시 눌러 주세요." -> Res.string.auth_status_store_failed
        "로그인 정보를 저장했어요. 계정 확인을 다시 시도해 주세요." -> Res.string.auth_status_member_check_pending
        "계정 화면을 준비하지 못했어요. 결과 확인을 다시 시도해 주세요." -> Res.string.auth_status_switch_failed
        "로그인 결과를 확인하지 못했어요. 결과 확인을 눌러 이어서 진행해 주세요." -> Res.string.auth_status_result_uncertain
        "로그인 정보를 준비하지 못했어요. 연결 상태를 확인한 후 다시 시도해 주세요." -> Res.string.auth_status_unavailable
        else -> null
    }
    return if (resource == null) message else stringResource(resource)
}
