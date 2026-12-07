package com.mapmory.shared.data.auth

import android.content.Context

class AndroidAuthTokenStore(context: Context, apiBaseUrl: String) : AuthTokenStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        authTokenStorageKey(apiBaseUrl).let { key ->
            if (key == "production") PreferencesName else "${PreferencesName}_$key"
        },
        Context.MODE_PRIVATE,
    )

    override fun load(): AuthTokens? {
        val payload = preferences.getString(TokensKey, null) ?: return null
        return checkNotNull(payload.toAuthTokensOrNull()) { "저장된 로그인 정보를 읽지 못했습니다." }
    }

    override fun save(tokens: AuthTokens) {
        check(preferences.edit().putString(TokensKey, tokens.toPayload()).commit()) {
            "인증 토큰을 저장하지 못했습니다."
        }
    }

    override fun pendingProvider(): AuthPendingRead = AuthPendingRead(preferences.getString("pending_provider", null))

    override fun markPendingProvider(provider: String?) {
        check(preferences.edit().putString("pending_provider", provider).commit()) {
            "계정 연결 상태를 저장하지 못했습니다."
        }
    }

    override fun recentLoginProvider() = AuthPendingRead(preferences.getString("recent_login_provider", null))

    override fun saveRecentLoginProvider(provider: String) {
        check(preferences.edit().putString("recent_login_provider", provider).commit())
    }

    override fun sessionProvider() = AuthPendingRead(preferences.getString(SessionProviderKey, null))

    override fun saveSessionProvider(provider: String?) {
        check(preferences.edit().putString(SessionProviderKey, provider).commit()) {
            "현재 계정 정보를 저장하지 못했습니다."
        }
    }

    override fun readRecoverySubject() = AuthRecoverySubjectRead(preferences.getString(RecoverySubjectKey, null))

    override fun discardTokensForRecovery(subject: String) {
        check(preferences.edit().putString(RecoverySubjectKey, subject).remove(TokensKey).commit()) {
            "복구에 필요한 계정 정보를 저장하지 못했습니다."
        }
    }

    override fun saveRecoveredTokens(tokens: AuthTokens) {
        check(preferences.edit().putString(TokensKey, tokens.toPayload()).remove(RecoverySubjectKey).commit()) {
            "복구한 로그인 정보를 저장하지 못했습니다."
        }
    }

    override fun clear() {
        check(preferences.edit().remove(TokensKey).remove(RecoverySubjectKey).commit()) {
            "인증 토큰을 삭제하지 못했습니다."
        }
        check(preferences.edit().remove(SessionProviderKey).commit()) {
            "현재 계정 정보를 삭제하지 못했습니다."
        }
    }
}

private fun AuthTokens.toPayload(): String = "$accessToken\n$refreshToken"

private fun String.toAuthTokensOrNull(): AuthTokens? {
    val parts = split('\n', limit = 2)
    if (parts.size != 2 || parts.any(String::isBlank)) return null
    return runCatching { AuthTokens(parts[0], parts[1]) }.getOrNull()
}

private const val PreferencesName = "mapmory_auth"
private const val TokensKey = "tokens"
private const val SessionProviderKey = "session_provider"
private const val RecoverySubjectKey = "recovery_subject"
