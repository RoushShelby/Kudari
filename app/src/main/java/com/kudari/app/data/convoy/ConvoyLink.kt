package com.kudari.app.data.convoy

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** The connection to the relay. Everything is called on one thread. */
interface ConvoyLink {
    interface Events {
        fun onMessage(bytes: ByteArray)
        /** The connection ended, or never came about. Not called after [close]. */
        fun onClosed(why: Closed)
    }

    enum class Role { CREATE, HOST, GUEST }

    enum class Closed {
        /** No signal, or the relay is having trouble. Worth trying again soon. */
        LOST,
        /** The relay has had all it can take for today. */
        BUSY,
        /** The relay took this phone's goodbye. */
        LEFT,
        /** The convoy is over, or there never was one. */
        ENDED,
        REMOVED,
        /** Joining has closed. For a phone that was in already, it means that it was removed. */
        NOT_LET_IN,
        FULL,
        /** The relay doesn't understand this version of Kudari. */
        OUTDATED
    }

    /** Closes the connection before, if there is one. */
    fun open(room: String, role: Role, token: String, events: Events)
    fun send(bytes: ByteArray)
    /** What was sent before still goes out. */
    fun close()
}

/** [ConvoyLink] over the internet. [relay] is its address, such as `https://example.org`. */
class RelayConvoyLink(
    private val relay: String,
    private val scope: CoroutineScope,
    client: OkHttpClient = OkHttpClient()
) : ConvoyLink {
    // The pings notice a dead zone. The relay answers them for free.
    private val client = client.newBuilder().pingInterval(PING_SECONDS, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null

    override fun open(room: String, role: ConvoyLink.Role, token: String, events: ConvoyLink.Events) {
        close()
        val request = Request.Builder()
            .url("$relay/v1/convoy/$room")
            // Not in the address, which servers in between may write down.
            .header("Kudari-Convoy", "${role.name.lowercase(java.util.Locale.US)} $token")
            .build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                scope.launch { if (webSocket === socket) events.onMessage(bytes.toByteArray()) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL, null)
                closed(webSocket, why(code))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                closed(webSocket, if (response == null) ConvoyLink.Closed.LOST else refused(response.code))
            }

            private fun closed(webSocket: WebSocket, why: ConvoyLink.Closed) {
                scope.launch {
                    if (webSocket !== socket) return@launch
                    socket = null
                    events.onClosed(why)
                }
            }
        })
    }

    override fun send(bytes: ByteArray) {
        socket?.send(bytes.toByteString())
    }

    override fun close() {
        socket?.let { if (!it.close(NORMAL, null)) it.cancel() }
        socket = null
    }

    private fun why(code: Int): ConvoyLink.Closed = when (code) {
        NORMAL -> ConvoyLink.Closed.LEFT
        4001 -> ConvoyLink.Closed.ENDED
        4002 -> ConvoyLink.Closed.REMOVED
        else -> ConvoyLink.Closed.LOST
    }

    private fun refused(status: Int): ConvoyLink.Closed = when (status) {
        400, 426 -> ConvoyLink.Closed.OUTDATED
        403 -> ConvoyLink.Closed.NOT_LET_IN
        404 -> ConvoyLink.Closed.ENDED
        409 -> ConvoyLink.Closed.FULL
        429 -> ConvoyLink.Closed.BUSY
        else -> ConvoyLink.Closed.LOST
    }

    private companion object {
        const val PING_SECONDS = 20L
        const val NORMAL = 1000
    }
}
