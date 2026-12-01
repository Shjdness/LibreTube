package com.github.libretube.util

import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.Response

/** Tie blocking response IO to the owning operation, including reads after response headers. */
internal suspend fun <T> Call.consumeCancellable(block: suspend (Response) -> T): T = withContext(Dispatchers.IO) {
    coroutineScope {
        val call = this@consumeCancellable
        val closer = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try { call.execute().use { block(it) } }
        finally { closer.cancel(); closer.join() }
    }
}
