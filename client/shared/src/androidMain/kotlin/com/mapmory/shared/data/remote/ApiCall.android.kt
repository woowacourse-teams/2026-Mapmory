package com.mapmory.shared.data.remote

import java.net.ConnectException
import java.net.UnknownHostException

internal actual fun Throwable.platformNetworkFailure(): PlatformNetworkFailure? = when (this) {
    is UnknownHostException -> PlatformNetworkFailure.Dns
    is ConnectException -> PlatformNetworkFailure.Connection
    else -> null
}
