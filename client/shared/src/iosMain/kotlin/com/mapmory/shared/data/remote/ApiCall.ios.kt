package com.mapmory.shared.data.remote

import io.ktor.client.engine.darwin.DarwinHttpRequestException
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSURLErrorCannotConnectToHost
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorDNSLookupFailed
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorNetworkConnectionLost
import platform.Foundation.NSURLErrorNotConnectedToInternet
import platform.Foundation.NSURLErrorTimedOut

@OptIn(ExperimentalForeignApi::class)
internal actual fun Throwable.platformNetworkFailure(): PlatformNetworkFailure? {
    if (this !is DarwinHttpRequestException || origin.domain != NSURLErrorDomain) return null
    return when (origin.code) {
        NSURLErrorCannotFindHost, NSURLErrorDNSLookupFailed -> PlatformNetworkFailure.Dns
        NSURLErrorTimedOut -> PlatformNetworkFailure.Timeout
        NSURLErrorCannotConnectToHost, NSURLErrorNetworkConnectionLost, NSURLErrorNotConnectedToInternet ->
            PlatformNetworkFailure.Connection
        else -> null
    }
}
