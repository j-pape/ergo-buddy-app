package nl.ergobuddy.core.group

/**
 * Compact binary form: version byte, type byte, then the fields (unsigned LEB128 numbers, length-prefixed UTF-8). Decoding is strict: anything out of
 * bounds, unknown, truncated or with bytes left over gives null. A newer version is rejected, not guessed at.
 */
object GroupCodec {
    const val VERSION = 1
    const val MAX_BYTES = 128
    const val MAX_NAME_LENGTH = 20
    private const val MAX_LETTER_BYTES = 8

    private const val PRESENCE = 1
    private const val START = 2
    private const val SCORE = 3
    private const val REMOVE = 4
    private const val END = 5
    private const val PING = 6
    private const val PONG = 7
    private const val LETTERS = 8
    private const val PROGRESS = 9
    private const val ROUND = 10
    private const val LIVE = 11
    private const val VERDICT = 12
    private const val TEAM = 13

    private const val MAX_TIME = 1L shl 52
    private const val MAX_BLOCK_MS = GroupWorkout.MAX_TOTAL_MS

    /** A name as it may be shown: trimmed, one line, no control or invisible formatting characters, 1..20 characters; null if nothing is left. */
    fun cleanName(raw: String): String? {
        val kept = raw.filter { isPlain(it) }.trim().take(MAX_NAME_LENGTH).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.trim()
        return kept.ifEmpty { null }
    }

    private fun isPlain(c: Char): Boolean = when (c.category) {
        CharCategory.CONTROL, CharCategory.FORMAT, CharCategory.PRIVATE_USE, CharCategory.UNASSIGNED,
        CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR,
        -> false
        else -> true
    }

    fun encode(message: GroupMessage): ByteArray {
        val w = Writer()
        w.byte(VERSION)
        when (message) {
            is GroupMessage.Presence -> {
                w.byte(PRESENCE)
                w.number(message.seq)
                w.text(message.name)
                w.number(message.joinedAtMs)
                val c = message.checks
                w.byte(bit(c.workoutReceived, 0) or bit(c.clockOk, 1) or bit(c.rowerConnected, 2) or bit(c.strokeSeen, 3))
                w.optional(message.leftAtMs)
                w.number(message.ackStartSeq)
            }
            is GroupMessage.Start -> {
                w.byte(START)
                w.number(message.seq)
                w.optional(message.startAtMs)
                w.number(message.workoutFingerprint)
            }
            is GroupMessage.Score -> {
                w.byte(SCORE)
                w.number(message.seq)
                w.number(message.blockIndex.toLong())
                w.number(message.elapsedMs)
                w.number(message.usableMs)
                w.number(message.inTargetMs)
                w.byte(if (message.final) 1 else 0)
            }
            is GroupMessage.Progress -> {
                w.byte(PROGRESS)
                w.number(message.seq)
                w.number(message.leg.toLong())
                w.number(message.distanceDm.toLong())
                w.number(message.elapsedMs)
                w.byte(if (message.final) 1 else 0)
            }
            is GroupMessage.Round -> {
                w.byte(ROUND)
                w.number(message.seq)
                w.number(message.round.toLong())
                w.number(message.points.toLong())
                w.number(message.streak.toLong())
                w.byte(if (message.final) 1 else 0)
            }
            is GroupMessage.Live -> {
                w.byte(LIVE)
                w.number(message.seq)
                w.number(message.value.toLong())
                w.number(message.score.toLong())
                w.byte(bit(message.out, 0) or bit(message.final, 1))
            }
            is GroupMessage.Verdict -> {
                w.byte(VERDICT)
                w.number(message.seq)
                w.number(message.step.toLong())
                w.number(message.value.toLong())
                w.text(message.target?.value.orEmpty())
            }
            is GroupMessage.Team -> {
                w.byte(TEAM)
                w.number(message.seq)
                w.text(message.target.value)
                w.byte(message.team)
            }
            is GroupMessage.Remove -> {
                w.byte(REMOVE)
                w.number(message.seq)
                w.text(message.target.value)
            }
            is GroupMessage.Letters -> {
                w.byte(LETTERS)
                w.number(message.seq)
                w.text(message.target.value)
                w.text(message.letters)
                w.number(message.slot.toLong())
            }
            is GroupMessage.End -> {
                w.byte(END)
                w.number(message.seq)
                w.number(message.endAtMs)
            }
            is GroupMessage.Ping -> {
                w.byte(PING)
                w.number(message.id)
                w.number(message.t0)
            }
            is GroupMessage.Pong -> {
                w.byte(PONG)
                w.number(message.id)
                w.number(message.t0)
                w.number(message.t1)
                w.number(message.t2)
            }
        }
        return w.bytes()
    }

    fun decode(bytes: ByteArray): GroupMessage? {
        if (bytes.size < 2 || bytes.size > MAX_BYTES) return null
        val r = Reader(bytes)
        if (r.byte() != VERSION) return null
        val message = when (r.byte()) {
            PRESENCE -> presence(r)
            START -> {
                val seq = r.time()
                val at = r.optional()
                val print = r.number(0xFFFFFFFFL)
                GroupMessage.Start(seq, at, print)
            }
            SCORE -> score(r)
            REMOVE -> {
                val seq = r.time()
                val target = r.text(MemberId.MAX_LENGTH)
                if (target != null && MemberId.isValid(target)) GroupMessage.Remove(seq, MemberId(target)) else null
            }
            LETTERS -> letters(r)
            PROGRESS -> progress(r)
            ROUND -> round(r)
            LIVE -> live(r)
            VERDICT -> verdict(r)
            TEAM -> team(r)
            END -> GroupMessage.End(r.time(), r.time())
            PING -> GroupMessage.Ping(r.time(), r.time())
            PONG -> GroupMessage.Pong(r.time(), r.time(), r.time(), r.time())
            else -> null
        }
        return if (r.failed || !r.atEnd) null else message
    }

    private fun presence(r: Reader): GroupMessage? {
        val seq = r.time()
        val name = r.text(MAX_NAME_LENGTH * 4) ?: return null
        val joined = r.time()
        val checks = r.byte()
        val left = r.optional()
        val ack = r.time()
        if (cleanName(name) != name || checks !in 0..15) return null
        return GroupMessage.Presence(
            seq, name, joined,
            ReadyChecks(checks and 1 != 0, checks and 2 != 0, checks and 4 != 0, checks and 8 != 0),
            left, ack,
        )
    }

    private fun letters(r: Reader): GroupMessage? {
        val seq = r.time()
        val target = r.text(MemberId.MAX_LENGTH) ?: return null
        val letters = r.text(MAX_LETTER_BYTES) ?: return null
        val slot = r.number(GroupConfig.MAX_LETTERS - 1L).toInt()
        // two capitals or digits as GroupInitials makes them; nothing else gets onto a screen
        if (!MemberId.isValid(target) || letters.length != 2 || !letters.all { it.isLetterOrDigit() && !it.isLowerCase() }) return null
        return GroupMessage.Letters(seq, MemberId(target), letters, slot)
    }

    private fun score(r: Reader): GroupMessage? {
        val seq = r.time()
        val block = r.number(GroupConfig.MAX_BLOCKS - 1L).toInt()
        val elapsed = r.number(MAX_BLOCK_MS)
        val usable = r.number(MAX_BLOCK_MS)
        val inTarget = r.number(MAX_BLOCK_MS)
        val final = r.byte()
        if (inTarget > usable || usable > elapsed || final !in 0..1) return null
        return GroupMessage.Score(seq, block, elapsed, usable, inTarget, final == 1)
    }

    private fun progress(r: Reader): GroupMessage? {
        val seq = r.time()
        val leg = r.number(GroupConfig.MAX_LEGS - 1L).toInt()
        val distance = r.number(GroupConfig.MAX_COURSE_DM.toLong()).toInt()
        val elapsed = r.number(MAX_BLOCK_MS)
        val final = r.byte()
        return if (final in 0..1) GroupMessage.Progress(seq, leg, distance, elapsed, final == 1) else null
    }

    private fun round(r: Reader): GroupMessage? {
        val seq = r.time()
        val round = r.number(GroupConfig.MAX_ROUNDS - 1L).toInt()
        val points = r.number(GroupConfig.MAX_POINTS.toLong()).toInt()
        val streak = r.number(GroupConfig.MAX_STREAK.toLong()).toInt()
        val final = r.byte()
        return if (final in 0..1) GroupMessage.Round(seq, round, points, streak, final == 1) else null
    }

    private fun live(r: Reader): GroupMessage? {
        val seq = r.time()
        val value = r.number(GroupConfig.MAX_VALUE.toLong()).toInt()
        val score = r.number(GroupConfig.MAX_POINTS.toLong()).toInt()
        val flags = r.byte()
        return if (flags in 0..3) GroupMessage.Live(seq, value, score, flags and 1 != 0, flags and 2 != 0) else null
    }

    private fun verdict(r: Reader): GroupMessage? {
        val seq = r.time()
        val step = r.number(GroupConfig.MAX_STEPS - 1L).toInt()
        val value = r.number(GroupConfig.MAX_VERDICT_VALUE.toLong()).toInt()
        val target = r.text(MemberId.MAX_LENGTH) ?: return null
        if (target.isNotEmpty() && !MemberId.isValid(target)) return null
        return GroupMessage.Verdict(seq, step, value, target.takeIf { it.isNotEmpty() }?.let(::MemberId))
    }

    private fun team(r: Reader): GroupMessage? {
        val seq = r.time()
        val target = r.text(MemberId.MAX_LENGTH) ?: return null
        val team = r.byte()
        return if (MemberId.isValid(target) && team in 0..1) GroupMessage.Team(seq, MemberId(target), team) else null
    }

    private fun bit(set: Boolean, index: Int): Int = if (set) 1 shl index else 0

    private class Writer {
        private val out = ArrayList<Byte>(32)
        fun byte(v: Int) { out.add(v.toByte()) }
        fun number(v: Long) {
            require(v >= 0) { "Only non-negative numbers are sent" }
            var rest = v
            while (rest >= 0x80) {
                byte((rest and 0x7F).toInt() or 0x80)
                rest = rest ushr 7
            }
            byte(rest.toInt())
        }
        fun optional(v: Long?) {
            byte(if (v == null) 0 else 1)
            if (v != null) number(v)
        }
        fun text(v: String) {
            val bytes = v.encodeToByteArray()
            byte(bytes.size)
            bytes.forEach { out.add(it) }
        }
        fun bytes(): ByteArray = out.toByteArray()
    }

    private class Reader(private val data: ByteArray) {
        private var at = 0
        var failed = false
            private set
        val atEnd: Boolean get() = at == data.size

        fun byte(): Int {
            if (at >= data.size) {
                failed = true
                return -1
            }
            return data[at++].toInt() and 0xFF
        }

        fun number(max: Long): Long {
            var result = 0L
            var shift = 0
            while (shift <= 56) {
                val b = byte()
                if (b < 0) return 0
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) {
                    if (result > max) failed = true
                    return result
                }
                shift += 7
            }
            failed = true
            return 0
        }

        fun time(): Long = number(MAX_TIME)

        fun optional(): Long? = when (byte()) {
            0 -> null
            1 -> time()
            else -> {
                failed = true
                null
            }
        }

        fun text(maxBytes: Int): String? {
            val length = byte()
            if (length < 0 || length > maxBytes || at + length > data.size) {
                failed = true
                return null
            }
            val text = runCatching { data.decodeToString(at, at + length, throwOnInvalidSequence = true) }.getOrNull()
            at += length
            if (text == null) failed = true
            return text
        }
    }
}
