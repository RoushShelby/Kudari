package com.kudari.app.data.convoy

import java.nio.ByteBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The rules of relay/src/index.js in memory, for one convoy and any number of simulated phones.
 * ConvoyRealRelayTest runs the same drives against the real one.
 */
class FakeRelay(private val scope: CoroutineScope, private val clock: () -> Long) {
    private class Car(val slot: Int, val token: String, var admitted: Boolean) {
        var phone: Phone? = null
        var last: ByteArray? = null
        var at = 0L
    }

    private val cars = mutableListOf<Car>()
    private var room: String? = null
    private var door = false
    private var next = 1

    /** Every message that went through, which is all that the relay's owner could ever see. */
    val seen = mutableListOf<ByteArray>()
    var busy = false

    fun phone() = Phone()

    inner class Phone : ConvoyLink {
        /** Like driving into a dead zone. */
        var signal = true
            set(value) {
                field = value
                if (!value) cut(ConvoyLink.Closed.LOST)
            }
        private var events: ConvoyLink.Events? = null
        private var car: Car? = null
        val isOpen: Boolean get() = car != null

        override fun open(room: String, role: ConvoyLink.Role, token: String, events: ConvoyLink.Events) {
            close()
            this.events = events
            when {
                !signal -> return cut(ConvoyLink.Closed.LOST)
                busy -> return cut(ConvoyLink.Closed.BUSY)
            }
            if (this@FakeRelay.room == null && role == ConvoyLink.Role.CREATE) {
                this@FakeRelay.room = room
                cars += Car(0, token, admitted = true)
            }
            if (this@FakeRelay.room != room) return cut(ConvoyLink.Closed.ENDED)
            var mine = cars.find { it.token == token }
            if (mine == null) {
                if (role != ConvoyLink.Role.GUEST || !door) return cut(ConvoyLink.Closed.NOT_LET_IN)
                if (cars.count { it.admitted } >= 10) return cut(ConvoyLink.Closed.FULL)
                mine = Car(next++, token, admitted = false).also(cars::add)
            }
            mine.phone = this
            car = mine
            hello(mine)
            if (mine.admitted) catchUp(mine)
        }

        override fun send(bytes: ByteArray) {
            seen += bytes
            val me = car ?: return
            val value = bytes.getOrNull(1)?.toInt() ?: 0
            val host = me.slot == 0
            when (bytes[0].toInt()) {
                1 -> if (me.admitted) {
                    me.last = bytes.copyOfRange(1, bytes.size)
                    me.at = clock()
                    toCars(share(me), me)
                }
                2 -> cars.find { it.slot == value }?.phone?.deliver(byteArrayOf(0x82.toByte(), me.slot.toByte()) + bytes.copyOfRange(2, bytes.size))
                3 -> {
                    check(host)
                    door = value == 1
                    if (!door) cars.filterNot { it.admitted }.forEach { drop(it, true) }
                }
                4 -> {
                    check(host)
                    val car = cars.find { it.slot == value && !it.admitted } ?: return
                    car.admitted = true
                    toCars(byteArrayOf(0x85.toByte(), value.toByte()))
                    hello(car)
                    catchUp(car)
                }
                5 -> {
                    check(host)
                    cars.find { it.slot == value }?.let { drop(it, true) }
                }
                6 -> {
                    check(host)
                    room = null
                    cars.toList().also { cars.clear() }.forEach { it.phone?.cut(ConvoyLink.Closed.ENDED) }
                }
                7 -> drop(me, false)
            }
        }

        override fun close() {
            car?.phone = null
            car = null
            events = null
        }

        fun cut(why: ConvoyLink.Closed) {
            val events = events ?: return
            close()
            scope.launch { events.onClosed(why) }
        }

        fun deliver(bytes: ByteArray) {
            val events = events ?: return
            scope.launch { if (this@Phone.events === events) events.onMessage(bytes) }
        }
    }

    private fun drop(car: Car, removed: Boolean) {
        cars -= car
        car.phone?.cut(if (removed) ConvoyLink.Closed.REMOVED else ConvoyLink.Closed.LEFT)
        if (car.admitted) toCars(byteArrayOf(0x83.toByte(), car.slot.toByte(), if (removed) 1 else 0))
    }

    private fun hello(car: Car) {
        val slots = if (car.admitted) cars.filter { it.admitted }.fold(0L) { all, c -> all or (1L shl c.slot) } else 0L
        car.phone?.deliver(
            ByteBuffer.allocate(15).put(0x84.toByte()).put(car.slot.toByte()).put(if (car.admitted) 1 else 0)
                .putInt(43_200).putLong(slots).array()
        )
    }

    private fun catchUp(car: Car) = cars.filter { it !== car && it.last != null }.forEach { car.phone?.deliver(share(it)) }

    private fun share(car: Car): ByteArray =
        ByteBuffer.allocate(6).put(0x81.toByte()).put(car.slot.toByte()).putInt(((clock() - car.at) / 1000).toInt()).array() + car.last!!

    private fun toCars(bytes: ByteArray, except: Car? = null) =
        cars.filter { it.admitted && it !== except }.forEach { it.phone?.deliver(bytes) }
}
