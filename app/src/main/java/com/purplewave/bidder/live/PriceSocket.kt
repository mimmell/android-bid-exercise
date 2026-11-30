package com.purplewave.bidder.live

import android.util.Log
import com.purplewave.bidder.data.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Live price feed for one item over a WebSocket. */
class PriceSocket(
    private val client: OkHttpClient,
    private val json: Json,
    baseUrl: String,
    private val auth: AuthRepository,
) : LiveUpdates {

    private val wsBaseUrl = baseUrl.replaceFirst("http", "ws")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<LiveEvent> = _events

    private var socket: WebSocket? = null

    override fun connect(itemId: String) {
        scope.launch {
            val token = auth.accessToken()
            val request = Request.Builder()
                .url("${wsBaseUrl}items/$itemId/live?token=$token")
                .build()
            socket = client.newWebSocket(request, listener)
        }
    }

    override fun disconnect() {
        socket?.close(1000, null)
        socket = null
    }

    private val listener = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            parse(text)?.let { _events.tryEmit(it) }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.i(TAG, "live updates closed: $code $reason")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.w(TAG, "live updates failed", t)
        }
    }

    private fun parse(text: String): LiveEvent? {
        val obj: JsonObject = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        fun str(key: String) = obj[key]?.jsonPrimitive?.contentOrNull
        fun dbl(key: String) = obj[key]?.jsonPrimitive?.double ?: 0.0
        return when (str("type")) {
            "price" -> LiveEvent.Price(dbl("currentBid"), dbl("minNextBid"), str("highBidder"))
            "outbid" -> LiveEvent.Outbid(dbl("amount"))
            "promo" -> LiveEvent.Promo(str("title").orEmpty(), str("body").orEmpty())
            "closed" -> LiveEvent.Closed(str("winner"), dbl("finalBid"))
            else -> null
        }
    }

    private companion object {
        const val TAG = "PriceSocket"
    }
}
