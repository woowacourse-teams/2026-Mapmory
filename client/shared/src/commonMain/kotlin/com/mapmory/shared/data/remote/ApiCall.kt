package com.mapmory.shared.data.remote

import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.serialization.JsonConvertException
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

internal suspend inline fun <T> apiCall(
    crossinline block: suspend () -> T,
): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error.toRemoteFailure())
}

internal enum class ConnectionFailureKind {
    UNAVAILABLE,
    TIMEOUT,
}

internal class MapmoryConnectionException(
    val kind: ConnectionFailureKind,
    cause: Throwable,
) : IllegalStateException(null, cause)

internal class MapmoryRemoteRequestException(
    cause: Throwable,
) : IllegalStateException(null, cause)

internal fun Throwable.toRemoteFailure(): Throwable {
    if (this is CancellationException) throw this
    if (this is MapmoryApiException || this is MapmoryConnectionException || this is MapmoryRemoteRequestException) {
        return this
    }

    val causes = generateSequence(this) { error -> error.cause }
    val isNameResolutionFailure = causes.any { error ->
        error is UnresolvedAddressException ||
            error.platformNetworkFailure() == PlatformNetworkFailure.Dns ||
            error.message.containsAny(NameResolutionMessageFragments)
    }
    if (isNameResolutionFailure) {
        return MapmoryConnectionException(ConnectionFailureKind.UNAVAILABLE, this)
    }

    val isTimeout = causes.any { error ->
        error is HttpRequestTimeoutException ||
            error is ConnectTimeoutException ||
            error is SocketTimeoutException ||
            error.platformNetworkFailure() == PlatformNetworkFailure.Timeout ||
            error.message.containsAny(TimeoutMessageFragments)
    }
    if (isTimeout) {
        return MapmoryConnectionException(ConnectionFailureKind.TIMEOUT, this)
    }

    val isConnectionFailure = causes.any { error ->
        error.platformNetworkFailure() == PlatformNetworkFailure.Connection ||
            error.message.containsAny(ConnectionMessageFragments)
    }
    val isResponseParsingFailure = causes.any { error ->
        error is JsonConvertException ||
            error is NoTransformationFoundException ||
            error is SerializationException
    }
    return if (isConnectionFailure) {
        MapmoryConnectionException(ConnectionFailureKind.UNAVAILABLE, this)
    } else if (isResponseParsingFailure) {
        MapmoryRemoteRequestException(this)
    } else if (this is IllegalArgumentException || this is MissingAccessTokenException) {
        this
    } else {
        MapmoryRemoteRequestException(this)
    }
}

private fun String?.containsAny(fragments: Set<String>): Boolean {
    val normalized = this?.lowercase() ?: return false
    return fragments.any(normalized::contains)
}

internal enum class PlatformNetworkFailure { Dns, Timeout, Connection }

internal expect fun Throwable.platformNetworkFailure(): PlatformNetworkFailure?

private val NameResolutionMessageFragments = setOf(
    "unable to resolve host",
    "no address associated with hostname",
    "could not resolve host",
    "nodename nor servname provided",
)
private val TimeoutMessageFragments = setOf("timed out", "timeout", "nsurlerrordomain code=-1001")
private val ConnectionMessageFragments = setOf(
    "failed to connect",
    "connection refused",
    "network is unreachable",
    "internet connection appears to be offline",
    "nsurlerrordomain code=-1009",
)
