package com.mapmory.shared.data.auth

import com.mapmory.shared.data.remote.MapmoryApiException
import kotlinx.coroutines.*
import kotlin.test.*

class SocialSessionTest {
    private val guest = AuthTokens("guest", "guest-refresh")
    private val social = AuthTokens("social", "social-refresh")
    private class Store(var tokens: AuthTokens? = null) : AuthTokenStore {
        var failRead = false
        var failWrite = false
        var pending: String? = null
        var recent: String? = null
        var sessionProvider: String? = null
        var allowClear = false
        override fun recentLoginProvider() = AuthPendingRead(recent)
        override fun saveRecentLoginProvider(provider: String) { recent = provider }
        override fun sessionProvider() = AuthPendingRead(sessionProvider)
        override fun saveSessionProvider(provider: String?) { sessionProvider = provider }
        var writes = 0
        override fun load(): AuthTokens? { check(!failRead); return tokens }
        override fun save(tokens: AuthTokens) { writes++; check(!failWrite); this.tokens = tokens }
        override fun clear() { check(allowClear) { "No implicit account deletion" }; tokens = null }
        override fun pendingProvider() = AuthPendingRead(pending)
        override fun markPendingProvider(provider: String?) { pending = provider }
    }
    private inner class Gateway : AuthGateway {
        var exchangeCalls = 0
        var refreshCalls = 0
        var guestCalls = 0
        var memberFailure = false
        var invalidAccess = false
        var invalidProof = false
        var exchangeFailure = false
        var expired = false
        var refreshErrorCode: String? = null
        var bearer: String? = null
        var memberProvider = MemberProvider.GOOGLE
        var issuedTokens = social
        var recoveredMemberId: Long? = null
        var recoveryFailure: Throwable? = null
        var exchangeBlock: (suspend () -> Unit)? = null
        override suspend fun loginAsGuest(): Result<AuthTokens> { guestCalls++; return Result.success(guest) }
        override suspend fun refresh(refreshToken: String): Result<AuthTokens> {
            refreshCalls++
            return refreshErrorCode?.let { Result.failure(apiError(it)) } ?: Result.success(guest)
        }
        override suspend fun socialLogin(provider: MemberProvider, idToken: String, accessToken: String?): Result<SocialSessionTokens> {
            exchangeCalls++; bearer = accessToken
            exchangeBlock?.invoke()
            if (invalidProof) return Result.failure(apiError("INVALID_GOOGLE_TOKEN"))
            if (invalidAccess) return Result.failure(apiError("INVALID_ACCESS_TOKEN"))
            if (expired) return Result.failure(apiError("EXPIRED_ACCESS_TOKEN"))
            if (exchangeFailure) return Result.failure(IllegalStateException("response lost"))
            return Result.success(SocialSessionTokens(issuedTokens, true))
        }
        override suspend fun logout(refreshToken: String) = Result.success(Unit)
        override suspend fun recoverSession(provider: MemberProvider, idToken: String, expectedMemberId: Long): Result<AuthTokens> {
            recoveredMemberId = expectedMemberId
            return recoveryFailure?.let { Result.failure(it) } ?: Result.success(issuedTokens)
        }
        override suspend fun member(accessToken: String, retryExpired: Boolean): Result<AccountMember> = if (memberFailure)
            Result.failure(IllegalStateException("offline")) else Result.success(AccountMember("닉네임", memberProvider))
    }

    @Test fun recentLoginMethodSurvivesLogoutAndSessionRecreation() = runBlocking {
        val store = Store().apply { allowClear = true }
        val gateway = Gateway()
        val session = GuestSessionManager(gateway, store)
        try {
            session.login(MemberProvider.GOOGLE, "proof").getOrThrow()
            assertEquals("GOOGLE", store.recent)
            assertEquals(MemberProvider.GOOGLE, session.state.value.recentLoginProvider)
            session.logout().getOrThrow()
            assertEquals(MemberProvider.GOOGLE, session.state.value.recentLoginProvider)
            assertEquals("GOOGLE", store.recent)
        } finally { session.close() }
        val recreated = GuestSessionManager(gateway, store)
        try { assertEquals(MemberProvider.GOOGLE, recreated.state.value.recentLoginProvider) }
        finally { recreated.close() }
    }

    @Test fun failedLoginDoesNotReplaceRecentSuccessfulMethod() = runBlocking {
        val store = Store().apply { recent = "KAKAO" }
        val gateway = Gateway().apply { exchangeFailure = true }
        val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.login(MemberProvider.GOOGLE, "proof").isFailure)
            assertEquals("KAKAO", store.recent)
            assertEquals(MemberProvider.KAKAO, session.state.value.recentLoginProvider)
        } finally { session.close() }
    }

    @Test fun refreshDuringPendingLoginKeepsRegistrationBlockedUntilDefiniteRejection() = runBlocking {
        val gateway = Gateway().apply { invalidProof = true }
        val session = GuestSessionManager(gateway, Store())
        var readyCalls = 0
        session.onSessionReady = { readyCalls++ }
        session.onBeforeAccountChanged = { readyCalls = 0 }
        gateway.exchangeBlock = {
            assertTrue(session.state.value.pendingLogin)
            session.refreshAfterUnauthorized(guest.accessToken).getOrThrow()
            assertEquals(0, readyCalls)
        }
        try {
            assertTrue(session.login(MemberProvider.GOOGLE, "invalid-proof").isFailure)
            assertFalse(session.state.value.pendingLogin)
            assertEquals(guest.accessToken, session.getAccessToken())
            assertEquals(1, readyCalls)
        } finally { session.close() }
    }

    @Test fun successfulSessionRestoreBackfillsRecentMethodAndGuestRestoreKeepsIt() = runBlocking {
        val store = Store(social)
        val gateway = Gateway()
        val session = GuestSessionManager(gateway, store)
        try {
            session.restore().getOrThrow()
            assertEquals("GOOGLE", store.recent)
            gateway.memberProvider = MemberProvider.GUEST
            session.restore().getOrThrow()
            assertEquals("GOOGLE", store.recent)
            assertEquals(MemberProvider.GOOGLE, session.state.value.recentLoginProvider)
        } finally { session.close() }
    }

    @Test fun invalidAccessRequiresFreshProviderProofAndOmitsPreviousSession() = runBlocking {
        val gateway = Gateway().apply { invalidAccess = true }
        val session = GuestSessionManager(gateway, Store())
        try {
            assertTrue(session.login(MemberProvider.GOOGLE, "old-proof").isFailure)
            assertTrue(session.state.value.needsProviderProof)
            assertTrue(session.state.value.recoveryRequired)
            gateway.invalidAccess = false
            session.login(MemberProvider.GOOGLE, "new-proof", recoverInvalidSession = true).getOrThrow()
            assertNull(gateway.bearer)
            assertFalse(session.state.value.pendingLogin)
        } finally { session.close() }
    }

    @Test fun localAccountLeaseDoesNotAuthenticateAndBlocksPendingTransitions() = runBlocking {
        val store = Store(); val gateway = Gateway(); val session = GuestSessionManager(gateway, store)
        try {
            assertEquals("cached", session.withLocalAccountLease { "cached" })
            assertEquals(0, gateway.guestCalls)
            assertEquals(0, gateway.refreshCalls)
            store.pending = "GOOGLE"
            assertNull(session.withLocalAccountLease { "wrong account" })
        } finally { session.close() }
    }

    @Test fun sameAccountReauthenticationRequiresMatchingJwtSubjectAndMemberProvider() = runBlocking {
        val old = AuthTokens(jwt(1), "old-refresh")
        val store = Store(old).apply { sessionProvider = MemberProvider.GOOGLE.name }
        val gateway = Gateway().apply { issuedTokens = AuthTokens(jwt(1), "new-refresh") }
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 })
        var invalidations = 0
        session.onAccountChanged = { invalidations++ }
        try {
            session.state.value.let { assertEquals(MemberProvider.GOOGLE, it.sessionProvider) }
            session.withAuthenticatedSession<Unit> { Result.failure(apiError("INVALID_ACCESS_TOKEN")) }
            val generation = session.state.value.generation

            val recovered = session.reauthenticateSameAccount(MemberProvider.GOOGLE, "fresh-proof")

            assertTrue(recovered.isSuccess)
            assertEquals("new-refresh", store.tokens?.refreshToken)
            assertEquals(MemberProvider.GOOGLE.name, store.sessionProvider)
            assertEquals(generation, session.state.value.generation)
            assertEquals(0, invalidations)
            assertEquals(0, gateway.exchangeCalls)
            assertEquals(1L, gateway.recoveredMemberId)
        } finally { session.close() }
    }

    @Test fun expiredLegacySessionCanRecoverWithNoProviderOrAnOldGuestMarker() = runBlocking {
        for (storedProvider in listOf(null, "GUEST")) {
            val original = AuthTokens("header.eyJzdWIiOiIxIiwiZXhwIjo5MDB9.signature", "expired-refresh")
            val store = Store(original).apply { sessionProvider = storedProvider; recent = "KAKAO" }
            val replacement = AuthTokens(jwt(1), "recovered-refresh")
            val gateway = Gateway().apply {
                refreshErrorCode = "INVALID_REFRESH_TOKEN"
                issuedTokens = replacement
            }
            val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 })
            session.onAccountChanged = { error("Same account recovery must preserve drafts and caches") }
            try {
                assertTrue(session.restore().isFailure)
                assertTrue(session.state.value.recoveryRequired)
                val generation = session.state.value.generation

                // A provider that does not match the stored account is rejected by the API.
                gateway.recoveryFailure = apiError("ACCOUNT_RECOVERY_MISMATCH")
                assertTrue(session.reauthenticateSameAccount(MemberProvider.KAKAO, "other-proof").isFailure)
                assertEquals(original, store.tokens)
                assertTrue(session.state.value.recoveryRequired)

                gateway.recoveryFailure = null
                session.reauthenticateSameAccount(MemberProvider.GOOGLE, "original-proof").getOrThrow()
                assertEquals(replacement, store.tokens)
                assertEquals("GOOGLE", store.sessionProvider)
                assertEquals(generation, session.state.value.generation)
                assertFalse(session.state.value.recoveryRequired)
                assertEquals(1L, gateway.recoveredMemberId)
                assertEquals(0, gateway.guestCalls)
                assertEquals(0, gateway.exchangeCalls)
            } finally { session.close() }
        }
    }

    @Test fun successfulRefreshDoesNotAssumeLegacySessionIsAGuest() = runBlocking {
        val store = Store(AuthTokens(jwt(1), "old-refresh"))
        val gateway = Gateway()
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 3000 })
        try {
            session.ensureAuthenticated().getOrThrow()
            assertEquals(1, gateway.refreshCalls)
            assertNull(session.state.value.sessionProvider)
            assertNull(store.sessionProvider)
        } finally { session.close() }
    }

    @Test fun sameAccountReauthenticationIsAllowedWhileRecoverableLocalSavesRemain() = runBlocking {
        val old = AuthTokens(jwt(1), "old-refresh")
        val store = Store(old).apply { sessionProvider = MemberProvider.GOOGLE.name }
        val gateway = Gateway().apply { issuedTokens = AuthTokens(jwt(1), "new-refresh") }
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 }).apply {
            canChangeAccount = { false }
        }
        try {
            session.withAuthenticatedSession<Unit> { Result.failure(apiError("INVALID_ACCESS_TOKEN")) }

            val recovered = session.reauthenticateSameAccount(MemberProvider.GOOGLE, "fresh-proof")

            assertTrue(recovered.isSuccess)
            assertEquals("new-refresh", store.tokens?.refreshToken)
        } finally { session.close() }
    }

    @Test fun startupRecoveryCanBeOpenedExplicitlyAfterRestoreFails() = runBlocking {
        val store = Store(guest)
        val gateway = Gateway().apply { refreshErrorCode = "INVALID_REFRESH_TOKEN" }
        val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.restore().isFailure)
            assertTrue(session.state.value.recoveryRequired)
            assertEquals(0L, session.state.value.recoveryPromptId)

            session.requestRecoveryPrompt()

            assertEquals(1L, session.state.value.recoveryPromptId)
            assertEquals(guest, store.tokens)
        } finally { session.close() }
    }

    @Test fun sameAccountReauthenticationFailsClosedWhenJwtSubjectDiffers() = runBlocking {
        val old = AuthTokens(jwt(1), "old-refresh")
        val store = Store(old).apply { sessionProvider = MemberProvider.GOOGLE.name }
        val gateway = Gateway().apply { issuedTokens = AuthTokens(jwt(2), "other-refresh") }
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 })
        try {
            session.withAuthenticatedSession<Unit> { Result.failure(apiError("INVALID_ACCESS_TOKEN")) }

            val recovered = session.reauthenticateSameAccount(MemberProvider.GOOGLE, "fresh-proof")

            assertTrue(recovered.isFailure)
            assertEquals(old, store.tokens)
            assertEquals(0, gateway.guestCalls)
            assertEquals(MemberProvider.GOOGLE, session.state.value.sessionProvider)
        } finally { session.close() }
    }

    @Test fun sameAccountReauthenticationFailsClosedWhenJwtSubjectIsMissing() = runBlocking {
        val old = AuthTokens("header.eyJleHAiOjIwMDB9.signature", "old-refresh")
        val store = Store(old).apply { sessionProvider = MemberProvider.GOOGLE.name }
        val gateway = Gateway().apply { issuedTokens = AuthTokens(jwt(1), "other-refresh") }
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 })
        try {
            session.withAuthenticatedSession<Unit> { Result.failure(apiError("INVALID_ACCESS_TOKEN")) }
            assertTrue(session.reauthenticateSameAccount(MemberProvider.GOOGLE, "fresh-proof").isFailure)
            assertEquals(old, store.tokens)
            assertNull(gateway.recoveredMemberId)
            assertEquals(0, gateway.guestCalls)
        } finally { session.close() }
    }

    @Test fun sameAccountReauthenticationFailsClosedWhenMeProviderDiffers() = runBlocking {
        val old = AuthTokens(jwt(1), "old-refresh")
        val store = Store(old).apply { sessionProvider = MemberProvider.GOOGLE.name }
        val gateway = Gateway().apply {
            issuedTokens = AuthTokens(jwt(1), "other-refresh")
            memberProvider = MemberProvider.KAKAO
        }
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 })
        try {
            session.withAuthenticatedSession<Unit> { Result.failure(apiError("INVALID_ACCESS_TOKEN")) }

            assertTrue(session.reauthenticateSameAccount(MemberProvider.GOOGLE, "fresh-proof").isFailure)
            assertEquals(old, store.tokens)
            assertEquals(0, gateway.guestCalls)
        } finally { session.close() }
    }

    private fun jwt(subject: Long) = "header.${when (subject) {
        1L -> "eyJzdWIiOiIxIiwiZXhwIjoyMDAwfQ"
        2L -> "eyJzdWIiOiIyIiwiZXhwIjoyMDAwfQ"
        else -> error("Unexpected test subject")
    }}.signature"

    @Test fun loginSavesNewTokensAndClearsAccountDataBeforePublishingSuccess() = runBlocking {
        val store = Store(); val gateway = Gateway(); val session = GuestSessionManager(gateway, store)
        var invalidations = 0
        session.onAccountChanged = { invalidations++; assertTrue(session.state.value.transitioning) }
        try {
            val member = session.login(MemberProvider.GOOGLE, "provider-proof").getOrThrow()
            assertEquals(MemberProvider.GOOGLE, member.provider)
            assertEquals("guest", gateway.bearer)
            assertEquals(social, store.tokens)
            assertNull(store.pending)
            assertEquals(2, invalidations)
            assertEquals(1, session.state.value.generation)
            assertTrue(session.state.value.guestAbandoned)
            assertFalse(session.state.value.pendingLogin)
        } finally { session.close() }
    }

    @Test fun saveFailureKeepsNewTokenAndRetriesOnlyPersistence() = runBlocking {
        val store = Store(); val gateway = Gateway(); val session = GuestSessionManager(gateway, store)
        try {
            session.ensureAuthenticated().getOrThrow()
            store.failWrite = true
            assertTrue(session.login(MemberProvider.GOOGLE, "proof").isFailure)
            assertEquals("social", session.getAccessToken())
            assertEquals("GOOGLE", store.pending)
            assertTrue(session.withAuthenticatedSession<Unit> { error("Must not run") }.isFailure)
            store.failWrite = false
            session.resumeLogin().getOrThrow()
            assertEquals(1, gateway.exchangeCalls)
            assertEquals(social, store.tokens)
            assertEquals(0, gateway.refreshCalls)
        } finally { session.close() }
    }

    @Test fun memberCheckFailureDoesNotExchangeAgain() = runBlocking {
        val gateway = Gateway(); val session = GuestSessionManager(gateway, Store())
        try {
            gateway.memberFailure = true
            assertTrue(session.login(MemberProvider.GOOGLE, "proof").isFailure)
            assertEquals("member_check", session.state.value.stage)
            gateway.memberFailure = false
            session.resumeLogin().getOrThrow()
            assertEquals(1, gateway.exchangeCalls)
        } finally { session.close() }
    }

    @Test fun lostResponseRequiresExplicitResumeAndNeverCreatesAnotherGuest() = runBlocking {
        val gateway = Gateway(); val session = GuestSessionManager(gateway, Store())
        try {
            gateway.exchangeFailure = true
            assertTrue(session.login(MemberProvider.GOOGLE, "proof").isFailure)
            assertTrue(session.state.value.pendingLogin)
            assertEquals(1, gateway.exchangeCalls)
            repeat(4) { assertTrue(session.withAuthenticatedSession { Result.success(Unit) }.isFailure) }
            gateway.exchangeFailure = false
            session.resumeLogin().getOrThrow()
            assertEquals(2, gateway.exchangeCalls)
            assertEquals(1, gateway.guestCalls)
        } finally { session.close() }
    }

    @Test fun pendingServerTransitionSurvivesProcessRecreationWithoutNewGuest() = runBlocking {
        val store = Store(social).apply { pending = "GOOGLE:saved" }
        val gateway = Gateway(); val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.ensureAuthenticated().isFailure)
            session.restore().getOrThrow()
            assertEquals(0, gateway.guestCalls)
            assertEquals(0, gateway.exchangeCalls)
            assertEquals(1, session.state.value.generation)
            assertNull(store.pending)
        } finally { session.close() }
    }

    @Test fun oldGuestAccessReportingSocialMemberIsNotProofThatNewRefreshWasSaved() = runBlocking {
        val store = Store(guest).apply { pending = "GOOGLE" }
        val gateway = Gateway() // The server already promoted this guest: /me would say GOOGLE.
        val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.restore().isFailure)
            assertTrue(session.state.value.pendingLogin)
            assertEquals(guest, store.tokens)
            assertEquals(0, session.state.value.generation)
            assertEquals(0, gateway.guestCalls)
        } finally { session.close() }
    }

    @Test fun pendingRecoveryReadFailureCanRetryReadingInsteadOfCreatingGuest() = runBlocking {
        val store = Store(social).apply { pending = "GOOGLE:saved"; failRead = true }
        val gateway = Gateway(); val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.restore().isFailure)
            assertTrue(session.state.value.pendingLogin)
            store.failRead = false
            session.resumeLogin().getOrThrow()
            assertEquals(0, gateway.guestCalls)
            assertNull(store.pending)
        } finally { session.close() }
    }

    @Test fun storageReadFailureNeverMintsGuest() = runBlocking {
        val store = Store().apply { failRead = true }
        val gateway = Gateway(); val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.login(MemberProvider.GOOGLE, "proof").isFailure)
            assertEquals(0, gateway.guestCalls)
            assertEquals(0, gateway.exchangeCalls)
        } finally { session.close() }
    }

    @Test fun activeOperationAndQueuedSaveBothPreventAccountMutation() = runBlocking {
        val gateway = Gateway(); val session = GuestSessionManager(gateway, Store())
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        try {
            val request = async { session.withAuthenticatedSession { entered.complete(Unit); release.await(); Result.success(Unit) } }
            entered.await()
            assertIs<AccountBusyException>(session.login(MemberProvider.GOOGLE, "proof").exceptionOrNull())
            assertEquals(0, gateway.exchangeCalls)
            release.complete(Unit); request.await()
            session.canChangeAccount = { false }
            assertIs<AccountBusyException>(session.login(MemberProvider.GOOGLE, "proof").exceptionOrNull())
            Unit
        } finally { release.complete(Unit); session.close() }
    }

    @Test fun duplicateLoginAndNewRequestsAreBlockedDuringExchange() = runBlocking {
        val gateway = Gateway(); val session = GuestSessionManager(gateway, Store())
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        gateway.exchangeBlock = { entered.complete(Unit); release.await() }
        try {
            val login = async { session.login(MemberProvider.GOOGLE, "proof") }
            entered.await()
            assertIs<AccountTransitionException>(session.login(MemberProvider.GOOGLE, "proof").exceptionOrNull())
            assertIs<AccountTransitionException>(session.withAuthenticatedSession<Unit> { error("Wrong account") }.exceptionOrNull())
            release.complete(Unit); login.await().getOrThrow()
            assertEquals(1, gateway.exchangeCalls)
        } finally { release.complete(Unit); session.close() }
    }

    @Test fun invalidRefreshNeedsExplicitRecoveryConsentAndNeverMintsGuest() = runBlocking {
        val gateway = Gateway().apply { refreshErrorCode = "INVALID_REFRESH_TOKEN" }
        val store = Store(guest)
        val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.login(MemberProvider.GOOGLE, "proof").isFailure)
            assertEquals(0, gateway.exchangeCalls)
            assertTrue(session.state.value.recoveryRequired)
            session.login(MemberProvider.GOOGLE, "proof", recoverInvalidSession = true).getOrThrow()
            assertNull(gateway.bearer)
            assertEquals(0, gateway.guestCalls)
            assertEquals(1, gateway.exchangeCalls)
        } finally { session.close() }
    }

    @Test fun terminalCredentialFailurePromptsOnlyForExplicitOperationAndPreservesGuestTokens() = runBlocking {
        val gateway = Gateway().apply { refreshErrorCode = "EXPIRED_REFRESH_TOKEN" }
        val store = Store(guest)
        val session = GuestSessionManager(gateway, store)
        try {
            assertTrue(session.withAuthenticatedSession<Unit>(promptOnAuthFailure = false) {
                error("Request must not run with an invalid refresh token")
            }.isFailure)
            assertTrue(session.state.value.recoveryRequired)
            assertEquals(0L, session.state.value.recoveryPromptId)

            assertTrue(session.withAuthenticatedSession<Unit>(promptOnAuthFailure = true) {
                error("Request must not run with an invalid refresh token")
            }.isFailure)
            assertEquals(1L, session.state.value.recoveryPromptId)
            assertEquals(guest, store.tokens)

            assertFalse(session.state.value.canRetryStoredCredentials)
            assertTrue(session.retryExistingCredentials().isFailure)
            assertEquals(1, gateway.refreshCalls)
            assertTrue(session.state.value.recoveryRequired)
            assertEquals(guest, store.tokens)
            assertEquals(0, gateway.guestCalls)
        } finally { session.close() }
    }

    @Test fun rejectedAccessTokenCanUseStoredRefreshToken() = runBlocking {
        val store = Store(AuthTokens(jwt(1), "refresh"))
        val gateway = Gateway()
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 })
        try {
            assertTrue(session.withAuthenticatedSession<Unit> {
                Result.failure(apiError("INVALID_ACCESS_TOKEN"))
            }.isFailure)
            assertEquals(0, gateway.refreshCalls)
            assertTrue(session.state.value.canRetryStoredCredentials)

            session.retryExistingCredentials().getOrThrow()
            assertEquals(1, gateway.refreshCalls)
            assertFalse(session.state.value.recoveryRequired)
            assertFalse(session.state.value.canRetryStoredCredentials)
            assertEquals(0, gateway.guestCalls)
        } finally { session.close() }
    }

    @Test fun lateAccessTokenFailureDoesNotReenableRejectedRefreshToken() = runBlocking {
        val original = AuthTokens(jwt(1), "refresh")
        val store = Store(original)
        val gateway = Gateway().apply { refreshErrorCode = "EXPIRED_REFRESH_TOKEN" }
        val session = GuestSessionManager(gateway, store, nowEpochSeconds = { 1000 })
        try {
            val requestStarted = CompletableDeferred<Unit>()
            val finishRequest = CompletableDeferred<Unit>()
            val lateFailure = async {
                session.withAuthenticatedSession<Unit> {
                    requestStarted.complete(Unit)
                    finishRequest.await()
                    Result.failure(apiError("INVALID_ACCESS_TOKEN"))
                }
            }
            requestStarted.await()
            session.withAuthenticatedSession<Unit> { Result.failure(apiError("INVALID_ACCESS_TOKEN")) }
            assertTrue(session.state.value.canRetryStoredCredentials)
            assertTrue(session.retryExistingCredentials().isFailure)
            assertFalse(session.state.value.canRetryStoredCredentials)

            finishRequest.complete(Unit)
            assertTrue(lateFailure.await().isFailure)
            assertFalse(session.state.value.canRetryStoredCredentials)
            assertTrue(session.retryExistingCredentials().isFailure)
            assertEquals(1, gateway.refreshCalls)
            assertEquals(original, store.tokens)
        } finally { session.close() }
    }

    @Test fun transientServerFailureDoesNotPromptForCredentialRecovery() = runBlocking {
        val original = AuthTokens(jwt(1), "refresh")
        val store = Store(original)
        val session = GuestSessionManager(Gateway(), store, nowEpochSeconds = { 1000 })
        try {
            val result = session.withAuthenticatedSession<Unit>(promptOnAuthFailure = true) {
                Result.failure(MapmoryApiException(503, "HTTP_503", null, null, null, emptyList()))
            }

            assertTrue(result.isFailure)
            assertFalse(session.state.value.recoveryRequired)
            assertEquals(0L, session.state.value.recoveryPromptId)
            assertEquals(original, store.tokens)
        } finally { session.close() }
    }

    @Test fun queueArrivingDuringSessionPreparationPreventsServerMutation() = runBlocking {
        val gateway = Gateway()
        val session = GuestSessionManager(gateway, Store())
        var checks = 0
        session.canChangeAccount = { ++checks == 1 }
        try {
            assertIs<AccountBusyException>(session.login(MemberProvider.GOOGLE, "proof").exceptionOrNull())
            assertEquals(0, gateway.exchangeCalls)
            assertFalse(session.state.value.pendingLogin)
            Unit
        } finally { session.close() }
    }

    @Test fun sessionDoesNotReplayOnTopOfHttpAuthRetry() = runBlocking {
        val gateway = Gateway().apply { expired = true }; val session = GuestSessionManager(gateway, Store())
        try {
            assertTrue(session.login(MemberProvider.KAKAO, "proof").isFailure)
            assertEquals(1, gateway.exchangeCalls)
            assertEquals(0, gateway.refreshCalls)
        } finally { session.close() }
    }

    private fun apiError(code: String) = MapmoryApiException(401, code, null, null, null, emptyList())
}
