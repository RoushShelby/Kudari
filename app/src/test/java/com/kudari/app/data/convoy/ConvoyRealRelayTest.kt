package com.kudari.app.data.convoy

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.Executors

/**
 * A short drive through the real relay, running on this computer: `npm run local` in relay/, and
 * KUDARI_RELAY set to its address. Skipped otherwise.
 */
class ConvoyRealRelayTest {
    @Test
    fun `three cars drive through the real relay`() {
        val relay = System.getenv("KUDARI_RELAY")
        assumeTrue("KUDARI_RELAY is not set", !relay.isNullOrEmpty())
        val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + thread)
        val client = OkHttpClient()
        fun car() = ConvoySession(RelayConvoyLink(relay!!.trimEnd('/'), scope, client), scope, { System.nanoTime() / 1_000_000 })

        runBlocking(thread) {
            suspend fun ConvoySession.until(what: String, ok: (ConvoySession.State) -> Boolean) = try {
                withTimeout(10_000) { state.first(ok) }
            } catch (e: Exception) {
                throw AssertionError("$what: ${state.value}", e)
            }
            fun ConvoySession.State.place(name: String) = members.find { it.car?.name == name && !it.isMe }?.car?.place

            val host = car().apply { start(ConvoyCar("Sam")) }
            val code = host.until("a code") { it.invite != null }.invite!!
            val kai = car().apply { join(ConvoyInvite.fromText(code)!!, ConvoyCar("Kai")) }
            val jo = car().apply { join(ConvoyInvite.fromText(code)!!, ConvoyCar("Jo")) }
            for (car in listOf(host, kai, jo)) car.until("three names") { s -> s.members.count { it.car?.name?.isNotEmpty() == true } == 3 }

            val place = ConvoyPlace(35.46661, -83.91923, 270)
            kai.update(ConvoyCar("Kai", place = place))
            for (car in listOf(host, jo)) assertEquals(place, car.until("Kai's place") { it.place("Kai") != null }.place("Kai"))

            host.closeJoining()
            val stranger = car().apply { join(ConvoyInvite.fromText(code)!!, ConvoyCar("Stranger")) }
            assertEquals(ConvoySession.End.JOINING_CLOSED, stranger.until("turned away") { it.end != null }.end)

            host.remove(host.state.value.members.first { it.car?.name == "Jo" }.slot)
            assertEquals(ConvoySession.End.REMOVED, jo.until("removed") { it.end != null }.end)
            // Locked with the new key.
            host.update(ConvoyCar("Sam", place = place, needsStop = true))
            kai.until("the host's place") { it.place("Sam") == place }

            host.leave()
            assertEquals(ConvoySession.End.ENDED, kai.until("the end") { it.end != null }.end)
        }
        scope.cancel()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        thread.close()
    }
}
