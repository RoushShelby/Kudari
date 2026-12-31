package com.kudari.app.data.convoy

import java.nio.ByteBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A car in the convoy, including the driver's own. */
data class ConvoyMember(
    /** Its number in this convoy, never used for another car. The host is 0. */
    val slot: Int,
    /** Null until its first message could be read. It is on the list all the same: nobody watches unseen. */
    val car: ConvoyCar?,
    /** When it was last heard from, by the session's own clock. */
    val seenAt: Long,
    val isMe: Boolean = false
) {
    val isHost: Boolean get() = slot == ConvoySession.HOST

    /** Its dot goes gray: no signal, or the app was closed. Parked cars say something less often. */
    fun isLost(now: Long): Boolean =
        !isMe && now - seenAt > if (car?.parked == true) ConvoySession.LOST_PARKED_MS else ConvoySession.LOST_MS
}

/**
 * One convoy, from the first scan to the end of the drive. Places are locked on this phone and only
 * opened on the others; the relay in between passes on what it can't read. Nothing is saved, and
 * everything known about the others is dropped when the convoy ends.
 *
 * Every call, and every event of [link], must come on the same thread.
 */
class ConvoySession(
    private val link: ConvoyLink,
    private val scope: CoroutineScope,
    /** Milliseconds that never jump, such as `SystemClock.elapsedRealtime()`. */
    private val clock: () -> Long,
    /** The time of day in milliseconds. It only puts messages in order. */
    private val wallClock: () -> Long = System::currentTimeMillis
) {
    enum class Phase {
        NONE,
        CONNECTING,
        /** Waiting for the host's phone to let this one in. */
        ASKING,
        ON,
        /** Was on. The others are shown where they were last seen. */
        NO_SIGNAL,
        /** The relay is over its limit for today. */
        PAUSED
    }

    enum class End { LEFT, ENDED, REMOVED, JOINING_CLOSED, FULL, OUTDATED, BAD_CODE }

    data class State(
        val phase: Phase = Phase.NONE,
        val isHost: Boolean = false,
        /** The text for the QR code while friends can join. */
        val invite: String? = null,
        val members: List<ConvoyMember> = emptyList(),
        /** Why there is no convoy anymore. */
        val end: End? = null
    )

    /** While friends can join. Forgetting it makes the QR code worthless. */
    private class Door(room: ByteArray) {
        val keys = ConvoyCrypto.Pair.create()
        val invite = ConvoyInvite(room, ConvoyCrypto.randomBytes(ConvoyInvite.SECRET_BYTES), keys.point)
    }

    private class Convoy(val room: ByteArray, val isHost: Boolean, var me: ConvoyCar) {
        val token = ConvoyCrypto.randomBytes(16).hex()
        var created = false
        var slot: Int? = if (isHost) HOST else null
        var key: ConvoyKey? = if (isHost) ConvoyKey.first() else null

        /** Host: the lock with each guest that was let in. */
        val guests = HashMap<Int, ConvoyHandshake>()
        var door: Door? = null

        /** Guest: the lock with the host. */
        var host: ConvoyHandshake? = null
        var askedAt: Long? = null

        val others = HashMap<Int, ConvoyMember>()
        /** The newest message of each car. An older one is a copy. */
        val orders = HashMap<Int, Long>()
        var lastOrder = 0L
        var sharedAt: Long? = null
    }

    private val current = MutableStateFlow(State())
    val state: StateFlow<State> = current.asStateFlow()

    private var convoy: Convoy? = null
    /** Left, but the relay may not know yet. */
    private var leaving: Convoy? = null
    private var connected = false
    private var tries = 0
    private var retry: Job? = null

    /** Starts a convoy, open for friends to join. */
    fun start(me: ConvoyCar) {
        reset(null)
        val new = Convoy(ConvoyCrypto.randomBytes(ConvoyInvite.ROOM_BYTES), isHost = true, me = me)
        new.door = Door(new.room)
        convoy = new
        show(Phase.CONNECTING)
        connect()
    }

    /** Asks to join the convoy of a scanned code. The others see [me], but its place only once it has one. */
    fun join(invite: ConvoyInvite, me: ConvoyCar) {
        reset(null)
        val handshake = ConvoyHandshake.asGuest(invite, ConvoyCrypto.Pair.create()) ?: return reset(End.BAD_CODE)
        convoy = Convoy(invite.room, isHost = false, me = me).apply { host = handshake }
        show(Phase.CONNECTING)
        connect()
    }

    /** Call this with every new place; it decides when to send. A changed [me] other than its place goes out at once. */
    fun update(me: ConvoyCar) {
        val convoy = convoy ?: return
        val before = convoy.me
        convoy.me = me
        val sharedAt = convoy.sharedAt
        val every = if (me.parked) EVERY_PARKED_MS else EVERY_MS
        val changed = me.copy(place = null) != before.copy(place = null) || (me.place == null) != (before.place == null)
        if (changed || sharedAt == null || clock() - sharedAt >= every) share()
        show()
    }

    /** Host: a new QR code. The one before stops working. */
    fun openJoining() {
        val convoy = convoy?.takeIf { it.isHost } ?: return
        convoy.door = Door(convoy.room)
        send(DOOR, 1)
        show()
    }

    /** Host: from here on the QR code is useless, wherever a picture of it ended up. */
    fun closeJoining() {
        val convoy = convoy?.takeIf { it.isHost } ?: return
        convoy.door = null
        send(DOOR, 0)
        show()
    }

    /** Host: takes a car out. The others get a new key, so it can't read anything from now on. */
    fun remove(slot: Int) {
        val convoy = convoy?.takeIf { it.isHost } ?: return
        if (convoy.guests.remove(slot) == null) return
        convoy.others.remove(slot)
        send(REMOVE, slot)
        // They have seen the code, so it has to change too.
        if (convoy.door != null) openJoining()
        changeKey(convoy)
        show()
    }

    /** Leaves, or ends the convoy for everyone when this phone started it. */
    fun leave() {
        val convoy = convoy ?: return
        val wasConnected = connected
        connected = false
        forget(End.LEFT)
        if (!convoy.created) {
            link.close()
        } else if (wasConnected) {
            leaving = convoy
            link.send(goodbye(convoy))
        } else {
            sayGoodbyeLater(convoy)
        }
    }

    // Connecting

    private fun connect() {
        val convoy = convoy ?: return
        connected = false
        link.open(convoy.room.hex(), role(convoy), convoy.token, object : ConvoyLink.Events {
            override fun onMessage(bytes: ByteArray) {
                if (convoy === this@ConvoySession.convoy) receive(convoy, bytes)
            }

            override fun onClosed(why: ConvoyLink.Closed) {
                if (convoy === this@ConvoySession.convoy) closed(convoy, why)
                // The signal went before the relay heard the goodbye.
                if (convoy === leaving) leftOrNot(convoy, why)
            }
        })
    }

    private fun role(convoy: Convoy) = when {
        !convoy.isHost -> ConvoyLink.Role.GUEST
        convoy.created -> ConvoyLink.Role.HOST
        else -> ConvoyLink.Role.CREATE
    }

    private fun closed(convoy: Convoy, why: ConvoyLink.Closed) {
        connected = false
        when (why) {
            ConvoyLink.Closed.LOST, ConvoyLink.Closed.BUSY -> {
                val busy = why == ConvoyLink.Closed.BUSY
                show(
                    when {
                        busy -> Phase.PAUSED
                        convoy.key != null && (convoy.created || !convoy.isHost) -> Phase.NO_SIGNAL
                        else -> Phase.CONNECTING
                    }
                )
                retry?.cancel()
                retry = scope.launch {
                    delay(if (busy) BUSY_MS else wait())
                    connect()
                }
            }
            ConvoyLink.Closed.LEFT, ConvoyLink.Closed.ENDED -> forget(End.ENDED)
            ConvoyLink.Closed.REMOVED -> forget(End.REMOVED)
            ConvoyLink.Closed.NOT_LET_IN -> forget(if (convoy.slot == null) End.JOINING_CLOSED else End.REMOVED)
            ConvoyLink.Closed.FULL -> forget(End.FULL)
            ConvoyLink.Closed.OUTDATED -> forget(End.OUTDATED)
        }
    }

    /** 1, 2, 4 seconds and so on, and a little random so that a whole convoy leaving a tunnel is spread out. */
    private fun wait(): Long = (FIRST_WAIT_MS shl tries.coerceAtMost(5)).coerceAtMost(LONGEST_WAIT_MS).also { tries++ } + (0L..500L).random()

    private fun goodbye(convoy: Convoy) = byteArrayOf(if (convoy.isHost) END else LEAVE)

    /** Until the relay knows, the others still see the last place. So this keeps trying, until it does. */
    private fun sayGoodbyeLater(convoy: Convoy, after: Long = wait()) {
        leaving = convoy
        retry = scope.launch {
            delay(after)
            link.open(convoy.room.hex(), role(convoy), convoy.token, object : ConvoyLink.Events {
                private var said = false

                override fun onMessage(bytes: ByteArray) {
                    if (!said) link.send(goodbye(convoy))
                    said = true
                }

                override fun onClosed(why: ConvoyLink.Closed) = leftOrNot(convoy, why)
            })
        }
    }

    private fun leftOrNot(convoy: Convoy, why: ConvoyLink.Closed) {
        if (leaving !== convoy) return
        when (why) {
            ConvoyLink.Closed.LOST -> sayGoodbyeLater(convoy)
            ConvoyLink.Closed.BUSY -> sayGoodbyeLater(convoy, BUSY_MS)
            else -> leaving = null
        }
    }

    private fun reset(end: End?) {
        link.close()
        connected = false
        forget(end)
    }

    /** Drops the keys and everything known about the others. */
    private fun forget(end: End?) {
        retry?.cancel()
        tries = 0
        leaving = null
        convoy?.apply {
            key?.bytes?.fill(0)
            others.clear()
            guests.clear()
            door = null
        }
        convoy = null
        current.value = State(end = end)
    }

    // Messages from the relay

    private fun receive(convoy: Convoy, bytes: ByteArray) {
        if (bytes.size < 2) return
        val slot = bytes[1].toInt() and 0xFF
        when (bytes[0].toInt() and 0xFF) {
            HELLO -> if (bytes.size >= HELLO_BYTES) hello(convoy, slot, bytes[2].toInt() == 1, ByteBuffer.wrap(bytes).getLong(7))
            SHARE_FROM -> if (bytes.size > 6) {
                val heldSeconds = ByteBuffer.wrap(bytes).getInt(2).toLong() and 0xFFFFFFFFL
                shared(convoy, slot, heldSeconds, bytes.copyOfRange(6, bytes.size))
            }
            DIRECT_FROM -> {
                val content = bytes.copyOfRange(2, bytes.size)
                if (convoy.isHost) asked(convoy, slot, content) else if (slot == HOST) keyed(convoy, content)
            }
            ADMITTED -> if (slot != convoy.slot && slot !in convoy.others) {
                convoy.others[slot] = ConvoyMember(slot, null, clock())
                show()
            }
            GONE -> gone(convoy, listOf(slot))
        }
    }

    private fun hello(convoy: Convoy, slot: Int, admitted: Boolean, slots: Long) {
        connected = true
        tries = 0
        convoy.slot = slot
        convoy.created = true
        convoy.askedAt = null
        if (convoy.isHost) send(DOOR, if (convoy.door == null) 0 else 1)
        if (admitted) {
            fun isIn(other: Int) = slots shr other and 1L == 1L
            for (other in 0 until MAX_SLOTS) {
                if (other == slot || !isIn(other)) continue
                if (convoy.isHost && other !in convoy.guests) {
                    // Removed while there was no signal.
                    send(REMOVE, other)
                } else if (other !in convoy.others) {
                    convoy.others[other] = ConvoyMember(other, null, clock())
                }
            }
            gone(convoy, (convoy.others.keys + convoy.guests.keys).filterNot(::isIn))
        }
        if (convoy.key == null) keepAsking(convoy)
        show(if (convoy.key == null) Phase.ASKING else Phase.ON)
        share()
    }

    private fun gone(convoy: Convoy, slots: List<Int>) {
        if (slots.isEmpty()) return
        convoy.others.keys.removeAll(slots.toSet())
        // Whoever left still has the key.
        if (convoy.isHost && convoy.guests.keys.removeAll(slots.toSet())) changeKey(convoy)
        show()
    }

    private fun shared(convoy: Convoy, slot: Int, heldSeconds: Long, message: ByteArray) {
        val key = convoy.key ?: return
        if (slot == convoy.slot) return
        // A guest that missed a change of key, such as in a dead zone, asks for the new one.
        if (!convoy.isHost && (ConvoyKey.numberOf(message) ?: 0) > key.number) return ask(convoy)
        val (order, car) = key.unlock(convoy.room, slot, message) ?: return
        if (order <= (convoy.orders[slot] ?: 0L)) return
        convoy.orders[slot] = order
        val trusted = if (slot == HOST) car else car.copy(destination = null, regroup = null)
        convoy.others[slot] = ConvoyMember(slot, trusted, clock() - heldSeconds * 1000)
        show()
    }

    /** Host: a phone wants the key, because it scanned the code or because it missed the newest one. */
    private fun asked(convoy: Convoy, slot: Int, message: ByteArray) {
        val known = convoy.guests[slot]
        if (known != null) {
            if (known.readAsk(message) != null) handOver(convoy, slot, known)
            return
        }
        val door = convoy.door
        val handshake = ConvoyHandshake.guestPointOf(message)?.let { point ->
            door?.let { ConvoyHandshake.asHost(it.invite, it.keys, point) }
        }
        val car = handshake?.readAsk(message)
        if (car == null || convoy.guests.size + 1 >= MAX_CARS) return send(REMOVE, slot)
        convoy.guests[slot] = handshake
        convoy.others[slot] = ConvoyMember(slot, car, clock())
        // The key first, so that it can read what the relay sends once it is let in.
        handOver(convoy, slot, handshake)
        send(ADMIT, slot)
        show()
    }

    /** Guest: the host handed over a key. */
    private fun keyed(convoy: Convoy, message: ByteArray) {
        val key = convoy.host?.readKey(message) ?: return
        if (key.number <= (convoy.key?.number ?: 0)) return
        convoy.key = key
        show(Phase.ON)
        share()
    }

    // Messages to the relay

    /** The host may be in a dead zone, and the relay doesn't keep what it can't pass on. */
    private fun keepAsking(convoy: Convoy) {
        retry?.cancel()
        retry = scope.launch {
            while (connected && convoy.key == null) {
                ask(convoy)
                delay(ASK_AGAIN_MS)
            }
        }
    }

    private fun ask(convoy: Convoy) {
        val handshake = convoy.host ?: return
        val now = clock()
        if (convoy.askedAt?.let { now - it < ASK_AGAIN_MS } == true) return
        convoy.askedAt = now
        sendTo(HOST, handshake.ask(convoy.me))
    }

    private fun handOver(convoy: Convoy, slot: Int, handshake: ConvoyHandshake) {
        convoy.key?.let { sendTo(slot, handshake.handOver(it)) }
    }

    private fun changeKey(convoy: Convoy) {
        val key = convoy.key?.next() ?: return
        convoy.key = key
        for ((slot, handshake) in convoy.guests) handOver(convoy, slot, handshake)
        // Also shows guests who are out of reach now that there is a new key.
        share()
    }

    private fun share() {
        val convoy = convoy ?: return
        val key = convoy.key ?: return
        val slot = convoy.slot ?: return
        if (!connected) return
        convoy.lastOrder = maxOf(convoy.lastOrder + 1, wallClock())
        convoy.sharedAt = clock()
        val me = if (convoy.isHost) convoy.me else convoy.me.copy(destination = null, regroup = null)
        link.send(byteArrayOf(SHARE) + key.lock(convoy.room, slot, convoy.lastOrder, me))
    }

    private fun send(kind: Byte, value: Int) {
        if (connected) link.send(byteArrayOf(kind, value.toByte()))
    }

    private fun sendTo(slot: Int, message: ByteArray) {
        if (connected) link.send(byteArrayOf(TO, slot.toByte()) + message)
    }

    private fun show(phase: Phase = current.value.phase) {
        val convoy = convoy ?: return
        val me = ConvoyMember(convoy.slot ?: ME_UNKNOWN, convoy.me, clock(), isMe = true)
        current.value = State(
            phase = phase,
            isHost = convoy.isHost,
            // Not before the relay knows the convoy, or a fast friend would be turned away.
            invite = convoy.door?.takeIf { convoy.created }?.invite?.toText(),
            members = (convoy.others.values + me).sortedBy { it.slot }
        )
    }

    companion object {
        const val HOST = 0
        const val MAX_CARS = 10

        const val EVERY_MS = 5_000L
        const val EVERY_PARKED_MS = 30_000L
        const val LOST_MS = 30_000L
        const val LOST_PARKED_MS = 90_000L

        private const val FIRST_WAIT_MS = 1_000L
        private const val LONGEST_WAIT_MS = 30_000L
        private const val BUSY_MS = 5 * 60_000L
        private const val ASK_AGAIN_MS = 5_000L
        private const val MAX_SLOTS = 64
        private const val ME_UNKNOWN = MAX_SLOTS

        // relay/README.md describes these.
        private const val SHARE: Byte = 0x01
        private const val TO: Byte = 0x02
        private const val DOOR: Byte = 0x03
        private const val ADMIT: Byte = 0x04
        private const val REMOVE: Byte = 0x05
        private const val END: Byte = 0x06
        private const val LEAVE: Byte = 0x07
        private const val SHARE_FROM = 0x81
        private const val DIRECT_FROM = 0x82
        private const val GONE = 0x83
        private const val HELLO = 0x84
        private const val ADMITTED = 0x85
        private const val HELLO_BYTES = 15
    }
}

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(java.util.Locale.US, it.toInt() and 0xFF) }
