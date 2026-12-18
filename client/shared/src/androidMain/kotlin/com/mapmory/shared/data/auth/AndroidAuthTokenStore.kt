package com.mapmory.shared.data.auth

import android.content.Context
import com.mapmory.shared.R

class AndroidAuthTokenStore(context: Context, apiBaseUrl: String) : AuthTokenStore {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        authTokenStorageKey(apiBaseUrl).let { key ->
            if (key == "production") PreferencesName else "${PreferencesName}_$key"
        },
        Context.MODE_PRIVATE,
    )

    override fun load(): AuthTokens? {
        val payload = preferences.getString(TokensKey, null) ?: return null
        return checkNotNull(payload.toAuthTokensOrNull()) { appContext.getString(R.string.platform_auth_stored_read_failed) }
    }

    override fun save(tokens: AuthTokens) {
        check(preferences.edit().putString(TokensKey, tokens.toPayload()).commit()) {
            appContext.getString(R.string.platform_auth_token_save_failed)
        }
    }

    override fun pendingProvider(): AuthPendingRead = AuthPendingRead(preferences.getString("pending_provider", null))

    override fun markPendingProvider(provider: String?) {
        check(preferences.edit().putString("pending_provider", provider).commit()) {
            appContext.getString(R.string.platform_auth_link_save_failed)
        }
    }

    override fun recentLoginProvider() = AuthPendingRead(preferences.getString("recent_login_provider", null))

    override fun saveRecentLoginProvider(provider: String) {
        check(preferences.edit().putString("recent_login_provider", provider).commit())
    }

    override fun sessionProvider() = AuthPendingRead(preferences.getString(SessionProviderKey, null))

    override fun saveSessionProvider(provider: String?) {
        check(preferences.edit().putString(SessionProviderKey, provider).commit()) {
            appContext.getString(R.string.platform_auth_account_save_failed)
        }
    }

    override fun readRecoverySubject() = AuthRecoverySubjectRead(preferences.getString(RecoverySubjectKey, null))

    override fun discardTokensForRecovery(subject: String) {
        check(preferences.edit().putString(RecoverySubjectKey, subject).remove(TokensKey).commit()) {
            appContext.getString(R.string.platform_auth_recovery_subject_save_failed)
        }
    }

    override fun saveRecoveredTokens(tokens: AuthTokens) {
        check(preferences.edit().putString(TokensKey, tokens.toPayload()).remove(RecoverySubjectKey).commit()) {
            appContext.getString(R.string.platform_auth_recovered_tokens_save_failed)
        }
    }

    override fun clear() {
        check(preferences.edit().remove(TokensKey).remove(RecoverySubjectKey).commit()) {
            appContext.getString(R.string.platform_auth_token_remove_failed)
        }
        check(preferences.edit().remove(SessionProviderKey).commit()) {
            appContext.getString(R.string.platform_auth_account_remove_failed)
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
