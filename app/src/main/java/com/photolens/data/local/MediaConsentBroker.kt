package com.photolens.data.local

import android.content.IntentSender
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges MediaStore consent dialogs (createDeleteRequest / createWriteRequest /
 * RecoverableSecurityException) from the data layer to the foreground Activity, so repository
 * code can simply `await` the user's answer. One request is shown at a time.
 */
@Singleton
class MediaConsentBroker @Inject constructor() {
    class Request(val intentSender: IntentSender) {
        internal val result = CompletableDeferred<Boolean>()
    }

    private val channel = Channel<Request>(Channel.UNLIMITED)
    private val serial = Mutex()

    /** Consumed by MainActivity, which launches each request and calls [complete]. */
    val requests: Flow<Request> = channel.receiveAsFlow()

    @Volatile var pending: Request? = null
        private set

    suspend fun request(intentSender: IntentSender): Boolean = serial.withLock {
        val req = Request(intentSender)
        pending = req
        channel.send(req)
        try { req.result.await() } finally { pending = null }
    }

    /** Delivers the dialog result to whoever is waiting (survives Activity recreation). */
    fun complete(granted: Boolean) { pending?.result?.complete(granted) }
}
