package com.kudari.app.data.garage

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A direct connection between two phones near each other. Everything is called on the main thread. */
interface SwapLink {
    interface Events {
        fun onFound(phone: String, name: String)
        /** Both sides must [accept]. [token] is the same on both phones and different every time. */
        fun onConnecting(phone: String, token: ByteArray)
        fun onConnected(phone: String)
        fun onMessage(phone: String, bytes: ByteArray)
        /** The connection ended, or never came about. */
        fun onClosed(phone: String)
        /** Advertising or searching could not start. */
        fun onUnavailable()
    }

    fun advertise(name: String, events: Events)
    fun search(events: Events)
    fun stopSearch()
    fun connect(phone: String)
    fun accept(phone: String)
    fun reject(phone: String)
    fun send(phone: String, bytes: ByteArray)
    fun disconnect(phone: String)
    /** Stops everything. */
    fun close()
}

/** Adding a friend with a code: makes one or looks for the phone that made it, then swaps cards. */
class CodeSwap(
    private val link: SwapLink,
    private val scope: CoroutineScope,
    /** Saves a friend's card, and returns it, or null when it is not a card to keep. */
    private val keep: suspend (List<String>) -> FriendCard?,
    private val slowWork: CoroutineDispatcher = Dispatchers.Default
) {
    sealed interface State {
        data object Idle : State
        data object Preparing : State
        data class Showing(val code: String) : State
        data object Looking : State
        data object Swapping : State
        /** [card] is null when the friend has no car to share yet. */
        data class Done(val card: FriendCard?) : State
        data class Stopped(val why: Why) : State
    }

    enum class Why { EXPIRED, NOT_FOUND, TOO_MANY_WRONG, UNAVAILABLE, FAILED }

    private val current = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = current.asStateFlow()

    private var jobs = mutableListOf<Job>()
    private var round: Round? = null

    /** Makes a new code. The one before stops working. */
    fun host(myCard: suspend () -> List<String>) {
        stop()
        current.value = State.Preparing
        launchJob {
            val card = myCard()
            val code = SwapCode.create()
            val salt = SwapBeacon.newSalt()
            val key = withContext(slowWork) { SwapKey.of(code, salt) }
            val hosting = Hosting(code, key, card)
            round = hosting
            current.value = State.Showing(code)
            link.advertise(SwapBeacon(salt, key.hint).toName(), hosting)
            delay(SwapCode.LIFETIME_MS)
            // A swap that has already started may finish.
            hosting.expired = true
            if (current.value is State.Showing && !hosting.connecting) end(State.Stopped(Why.EXPIRED))
        }
    }

    /** Sends [myCard] from now on, such as after the driver picked another car. The code stays the same. */
    fun useCard(myCard: List<String>) {
        round?.myCard = myCard
    }

    /** Looks nearby for the phone that shows [code]. */
    fun join(code: String, myCard: suspend () -> List<String>) {
        stop()
        current.value = State.Looking
        launchJob {
            val joining = Joining(code, myCard())
            round = joining
            link.search(joining)
            // A swap that is under way when the time is up may finish, or go back to looking.
            while (true) {
                delay(SEARCH_MS)
                // Found only just in time: connecting gets the time it needs.
                if (current.value is State.Looking && joining.connecting) delay(QUIET_MS)
                if (current.value is State.Looking) end(State.Stopped(Why.NOT_FOUND))
            }
        }
    }

    private fun launchJob(work: suspend CoroutineScope.() -> Unit): Job = scope.launch(block = work).also(jobs::add)

    /** Ends whatever is going on. A shown code stops working. */
    fun stop() = end(State.Idle)

    private fun end(state: State) {
        round = null
        link.close()
        current.value = state
        val old = jobs
        jobs = mutableListOf()
        old.forEach { it.cancel() }
    }

    /** What both sides share: one connection at a time, given up when it goes quiet. */
    private abstract inner class Round(private val side: SwapSide, var myCard: List<String>) : SwapLink.Events {
        protected var phone: String? = null
        private var session: SwapSession? = null
        private var quiet: Job? = null
        private var received: List<String>? = null
        private var finished = false

        /** A phone was found, but hasn't shown yet that it has the code. */
        open val connecting: Boolean get() = phone != null

        protected val active: Boolean get() = round === this && !finished

        protected fun begin(phone: String, key: SwapKey, token: ByteArray) {
            this.phone = phone
            session = SwapSession(side, key, token, myCard)
            watch()
            link.accept(phone)
        }

        override fun onConnected(phone: String) {
            if (!active || phone != this.phone) return
            watch()
            session?.start()?.forEach { link.send(phone, it) }
        }

        override fun onMessage(phone: String, bytes: ByteArray) {
            if (!active || phone != this.phone) return
            val step = session?.receive(bytes) ?: return
            watch()
            if (step.problem != null) {
                drop()
                onProblem(step.problem)
                return
            }
            // Only a phone that proved it has the code gets this far.
            current.value = State.Swapping
            step.send.forEach { link.send(phone, it) }
            step.card?.let { received = it }
            if (step.finished) finish()
        }

        override fun onClosed(phone: String) {
            if (!active || phone != this.phone) return
            // The friend's card is all here, so a connection lost right after it does no harm.
            if (received != null) {
                finish()
            } else {
                forget()
                onLost()
            }
        }

        override fun onUnavailable() {
            if (active) end(State.Stopped(Why.UNAVAILABLE))
        }

        private fun finish() {
            finished = true
            quiet?.cancel()
            val lines = received.orEmpty()
            launchJob {
                val card = if (lines.isEmpty()) null else keep(lines)
                // A driver without a car sends no card, but may still send a crew's list.
                val noCard = lines.all { FriendCardCode.decode(it) is FriendCardCode.Scan.Crew }
                val result = if (card == null && !noCard) State.Stopped(Why.FAILED) else State.Done(card)
                current.value = result
                // The last message needs a moment to arrive before the connection is closed.
                delay(CLOSE_MS)
                if (round === this@Round) end(result)
            }
        }

        private fun watch() {
            quiet?.cancel()
            quiet = launchJob {
                delay(QUIET_MS)
                if (!active) return@launchJob
                if (received != null) {
                    finish()
                } else {
                    drop()
                    onLost()
                }
            }
        }

        private fun drop() {
            phone?.let(link::disconnect)
            forget()
        }

        private fun forget() {
            quiet?.cancel()
            phone = null
            session = null
        }

        protected abstract fun onProblem(problem: SwapSession.Problem)
        protected abstract fun onLost()
    }

    private inner class Hosting(private val code: String, private val key: SwapKey, card: List<String>) : Round(SwapSide.HOST, card) {
        var expired = false
        private var wrong = 0

        override fun onFound(phone: String, name: String) = Unit

        override fun onConnecting(phone: String, token: ByteArray) {
            if (!active || expired || this.phone != null) link.reject(phone) else begin(phone, key, token)
        }

        override fun onProblem(problem: SwapSession.Problem) {
            wrong++
            if (wrong >= SwapCode.MAX_WRONG) end(State.Stopped(Why.TOO_MANY_WRONG)) else onLost()
        }

        override fun onLost() {
            if (expired) end(State.Stopped(Why.EXPIRED)) else current.value = State.Showing(code)
        }
    }

    private inner class Joining(private val code: String, card: List<String>) : Round(SwapSide.GUEST, card) {
        private val keys = HashMap<String, SwapKey>()
        private var asked: String? = null
        private var tries = 0

        override val connecting: Boolean get() = asked != null

        override fun onFound(phone: String, name: String) {
            val beacon = SwapBeacon.fromName(name) ?: return
            launchJob {
                val key = withContext(slowWork) { SwapKey.of(code, beacon.salt) }
                if (!active || asked != null || !beacon.matches(key)) return@launchJob
                keys[phone] = key
                asked = phone
                // Searching while connecting makes connecting slow and likely to fail.
                link.stopSearch()
                link.connect(phone)
            }
        }

        override fun onConnecting(phone: String, token: ByteArray) {
            val key = keys[phone]
            if (!active || phone != asked || key == null) link.reject(phone) else begin(phone, key, token)
        }

        override fun onClosed(phone: String) {
            // Never got as far as connecting.
            if (active && this.phone == null && phone == asked) onLost() else super.onClosed(phone)
        }

        override fun onProblem(problem: SwapSession.Problem) = onLost()

        /** Connections between phones often fail the first time, so it looks again. */
        override fun onLost() {
            asked = null
            tries++
            if (tries >= MAX_TRIES) {
                end(State.Stopped(Why.NOT_FOUND))
                return
            }
            current.value = State.Looking
            launchJob {
                delay(RETRY_MS)
                if (active && asked == null) link.search(this@Joining)
            }
        }
    }

    private companion object {
        const val SEARCH_MS = 60_000L
        const val QUIET_MS = 20_000L
        const val RETRY_MS = 1_000L
        const val CLOSE_MS = 2_000L
        const val MAX_TRIES = 4
    }
}
