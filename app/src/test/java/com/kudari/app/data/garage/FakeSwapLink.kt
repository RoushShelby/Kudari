package com.kudari.app.data.garage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Phones near each other, without any radio: messages arrive a moment later, on the caller's thread. */
class FakeAir(private val scope: CoroutineScope, private val messageMs: Long = 10) {
    private val links = mutableListOf<Link>()
    private var connections = 0

    /** How many of the next connections fail before they are made. */
    var failing = 0
    var available = true

    fun link(): Link = Link("phone-${links.size}").also { links += it }

    private fun later(action: () -> Unit) {
        scope.launch {
            delay(messageMs)
            action()
        }
    }

    inner class Link(private val phone: String) : SwapLink {
        var name: String? = null
            private set
        private var hosting: SwapLink.Events? = null
        private var searching: SwapLink.Events? = null
        private var events: SwapLink.Events? = null
        private var other: Link? = null
        private var accepted = false

        /** Messages lost on the way, from now on. */
        var silent = false

        override fun advertise(name: String, events: SwapLink.Events) {
            if (!available) return later(events::onUnavailable)
            this.name = name
            hosting = events
            this.events = events
            links.forEach { it.look() }
        }

        override fun search(events: SwapLink.Events) {
            if (!available) return later(events::onUnavailable)
            searching = events
            this.events = events
            look()
        }

        private fun look() {
            val events = searching ?: return
            links.filter { it !== this && it.name != null }.forEach { host ->
                val name = host.name!!
                later { if (searching === events) events.onFound(host.phone, name) }
            }
        }

        override fun stopSearch() {
            searching = null
        }

        override fun connect(phone: String) {
            val mine = events ?: return
            val host = links.first { it.phone == phone }
            val theirs = host.hosting
            if (theirs == null || failing > 0) {
                failing--
                return later { mine.onClosed(phone) }
            }
            val token = ByteArray(32) { connections.toByte() }
            connections++
            other = host
            host.other = this
            later {
                mine.onConnecting(host.phone, token)
                theirs.onConnecting(this.phone, token)
            }
        }

        override fun accept(phone: String) {
            accepted = true
            val with = other ?: return
            if (!with.accepted) return
            later {
                events?.onConnected(with.phone)
                with.events?.onConnected(this.phone)
            }
        }

        override fun reject(phone: String) = disconnect(phone)

        override fun send(phone: String, bytes: ByteArray) {
            val with = other ?: return
            if (!silent) later { with.events?.onMessage(this.phone, bytes) }
        }

        override fun disconnect(phone: String) {
            val with = other ?: return
            other = null
            accepted = false
            with.other = null
            with.accepted = false
            later { with.events?.onClosed(this.phone) }
        }

        override fun close() {
            other?.let { disconnect(it.phone) }
            name = null
            hosting = null
            searching = null
            events = null
        }
    }
}
