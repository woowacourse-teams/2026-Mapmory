package com.mapmory.android

import androidx.activity.ComponentActivity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.kakao.sdk.common.KakaoSdk
import com.kakao.sdk.common.model.ClientError
import com.kakao.sdk.common.model.ClientErrorCause
import com.kakao.sdk.user.UserApiClient
import com.mapmory.shared.presentation.auth.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class AndroidSocialLoginLauncher(private val activity: ComponentActivity) : SocialLoginLauncher {
    override val providers = listOf(SocialProvider.GOOGLE, SocialProvider.KAKAO)
    override fun launch(provider: SocialProvider, onResult: (SocialLoginResult) -> Unit) {
        when (provider) {
            SocialProvider.GOOGLE -> activity.lifecycleScope.launch {
                val clientId = activity.getString(R.string.mapmory_google_web_client_id)
                if (clientId.isBlank()) {
                    onResult(SocialLoginFailure(activity.getString(R.string.platform_auth_google_not_ready))); return@launch
                }
                try {
                    val request = GetCredentialRequest(listOf(GetSignInWithGoogleOption.Builder(clientId).build()))
                    val response = CredentialManager.create(activity).getCredential(activity, request)
                    val proof = GoogleIdTokenCredential.createFrom(response.credential.data)
                    onResult(SocialLoginSuccess(SocialCredential(provider, idToken = proof.idToken, displayName = proof.displayName)))
                } catch (_: GetCredentialCancellationException) {
                    onResult(SocialLoginCancelled)
                } catch (error: CancellationException) {
                    onResult(SocialLoginCancelled)
                    throw error
                } catch (_: Exception) { onResult(SocialLoginFailure(activity.getString(R.string.platform_auth_google_retry))) }
            }
            SocialProvider.KAKAO -> {
                val key = activity.getString(R.string.mapmory_kakao_native_app_key)
                if (key.isBlank()) { onResult(SocialLoginFailure(activity.getString(R.string.platform_auth_kakao_not_ready))); return }
                KakaoSdk.init(activity.applicationContext, key)
                val callback: (com.kakao.sdk.auth.model.OAuthToken?, Throwable?) -> Unit = { token, error ->
                    when {
                        error is ClientError && error.reason == ClientErrorCause.Cancelled -> onResult(SocialLoginCancelled)
                        !token?.idToken.isNullOrBlank() -> onResult(SocialLoginSuccess(SocialCredential(provider, idToken = token.idToken)))
                        token != null && error == null -> onResult(SocialLoginFailure(activity.getString(R.string.platform_auth_kakao_missing_id)))
                        else -> onResult(SocialLoginFailure(activity.getString(R.string.platform_auth_kakao_retry)))
                    }
                }
                if (UserApiClient.instance.isKakaoTalkLoginAvailable(activity)) {
                    UserApiClient.instance.loginWithKakaoTalk(activity) { token, error ->
                        if (error != null && !(error is ClientError && error.reason == ClientErrorCause.Cancelled)) {
                            UserApiClient.instance.loginWithKakaoAccount(activity, callback = callback)
                        } else callback(token, error)
                    }
                } else UserApiClient.instance.loginWithKakaoAccount(activity, callback = callback)
            }
            SocialProvider.APPLE -> onResult(SocialLoginFailure(activity.getString(R.string.platform_auth_apple_ios_only)))
        }
    }
}
