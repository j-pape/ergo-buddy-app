package nl.ergobuddy.core.group

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The fixtures in contracts/group/ come from this code and are read by the relay's tests: the same bytes, the same verdicts and the same
 * forwarding on both sides. The folder is read-only for the Docker build, so after a deliberate change: run with the environment variable
 * `ERGOBUDDY_EXPORT_CONTRACTS=1` and copy core/build/group-fixtures/ over contracts/group/fixtures/.
 */
class GroupContractTest {
    private val folder = File("../../contracts/group/fixtures")

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun text(value: String) = "\"" + value.flatMap {
        when {
            it == '"' || it == '\\' -> "\\$it".toList()
            it.code in 0x20..0x7E -> listOf(it)
            else -> ("\\u" + it.code.toString(16).padStart(4, '0')).toList()
        }
    }.joinToString("") + "\""

    private fun json(m: GroupMessage): String {
        val fields: List<Pair<String, Any?>> = when (m) {
            is GroupMessage.Presence -> listOf(
                "type" to text("presence"), "seq" to m.seq, "name" to text(m.name), "joinedAtMs" to m.joinedAtMs,
                "checks" to (
                    (if (m.checks.workoutReceived) 1 else 0) or (if (m.checks.clockOk) 2 else 0) or
                        (if (m.checks.rowerConnected) 4 else 0) or (if (m.checks.strokeSeen) 8 else 0)
                    ),
                "leftAtMs" to m.leftAtMs, "ackStartSeq" to m.ackStartSeq,
            )
            is GroupMessage.Start -> listOf(
                "type" to text("start"), "seq" to m.seq, "startAtMs" to m.startAtMs, "workoutFingerprint" to m.workoutFingerprint,
            )
            is GroupMessage.Score -> listOf(
                "type" to text("score"), "seq" to m.seq, "blockIndex" to m.blockIndex, "elapsedMs" to m.elapsedMs, "usableMs" to m.usableMs,
                "inTargetMs" to m.inTargetMs, "final" to m.final,
            )
            is GroupMessage.Remove -> listOf("type" to text("remove"), "seq" to m.seq, "target" to text(m.target.value))
            is GroupMessage.Letters -> listOf(
                "type" to text("letters"), "seq" to m.seq, "target" to text(m.target.value), "letters" to text(m.letters), "slot" to m.slot,
            )
            is GroupMessage.End -> listOf("type" to text("end"), "seq" to m.seq, "endAtMs" to m.endAtMs)
            is GroupMessage.Round -> listOf(
                "type" to text("round"), "seq" to m.seq, "round" to m.round, "points" to m.points, "streak" to m.streak, "final" to m.final,
            )
            is GroupMessage.Progress -> listOf(
                "type" to text("progress"), "seq" to m.seq, "leg" to m.leg, "distanceDm" to m.distanceDm, "elapsedMs" to m.elapsedMs, "final" to m.final,
            )
            is GroupMessage.Live -> listOf(
                "type" to text("live"), "seq" to m.seq, "value" to m.value, "score" to m.score, "out" to m.out, "final" to m.final,
            )
            is GroupMessage.Verdict -> listOf(
                "type" to text("verdict"), "seq" to m.seq, "step" to m.step, "value" to m.value, "target" to m.target?.let { text(it.value) },
            )
            is GroupMessage.Team -> listOf("type" to text("team"), "seq" to m.seq, "target" to text(m.target.value), "team" to m.team)
            is GroupMessage.Ping -> listOf("type" to text("ping"), "id" to m.id, "t0" to m.t0)
            is GroupMessage.Pong -> listOf("type" to text("pong"), "id" to m.id, "t0" to m.t0, "t1" to m.t1, "t2" to m.t2)
        }
        return fields.joinToString(", ", "{", "}") { (key, value) -> "\"$key\": $value" }
    }

    private val valid: List<Pair<String, GroupMessage>> = listOf(
        "presence in the lobby" to GroupMessage.Presence(1_798_000_000_000, "Sanne", 1_798_000_000_000, ReadyChecks(true, true, false, true), null, 0),
        "presence of someone who left, name with accent and emoji" to GroupMessage.Presence(2, "Zoë 🚣", 0, ReadyChecks(), 99, 7),
        "start" to GroupMessage.Start(3, 1_798_000_010_000, 4_000_000_000),
        "start cancelled" to GroupMessage.Start(4, null, 0),
        "score" to GroupMessage.Score(5, 199, 14_400_000, 14_000_000, 13_000_000, true),
        "score at the start" to GroupMessage.Score(6, 0, 0, 0, 0, false),
        "remove" to GroupMessage.Remove(7, MemberId("a1_B-2")),
        "end" to GroupMessage.End(8, 1_798_000_500_000),
        "ping" to GroupMessage.Ping(1, 123_456),
        "letters" to GroupMessage.Letters(9, MemberId("a1_B-2"), "JP", 0),
        "letters with a digit and the last colour" to GroupMessage.Letters(10, MemberId("a1_B-2"), "Z9", 59),
        "pong" to GroupMessage.Pong(1, 123_456, 1_798_000_000_123, 1_798_000_000_124),
        "place in a race" to GroupMessage.Progress(11, 0, 12_345, 250_100, false),
        "finished leg, the furthest and latest there is" to GroupMessage.Progress(12, 7, 100_000, 14_400_000, true),
        "running points of a bingo round" to GroupMessage.Round(13, 0, 6, 3, false),
        "finished round, the highest there is" to GroupMessage.Round(14, 15, 1_000_000, 1_000, true),
        "a live figure" to GroupMessage.Live(15, 87, 120, false, false),
        "the last live figure of someone who is out, the highest there is" to GroupMessage.Live(16, 100_000, 1_000_000, true, true),
        "a decision about a team" to GroupMessage.Verdict(17, 0, 1, null),
        "a decision about a player, the highest there is" to GroupMessage.Verdict(18, 99, 1_000, MemberId("a1_B-2")),
        "team" to GroupMessage.Team(19, MemberId("a1_B-2"), 1),
    )

    private fun invalid(): List<Pair<String, ByteArray>> {
        fun of(m: GroupMessage) = GroupCodec.encode(m)
        val presence = of(valid.first().second)
        return listOf(
            "empty" to ByteArray(0),
            "only a version" to byteArrayOf(1),
            "another version" to byteArrayOf(2, 6, 0, 0),
            "unknown type" to byteArrayOf(1, 99, 0),
            "truncated" to presence.copyOf(presence.size - 1),
            "bytes left over" to presence + 0,
            "too long" to ByteArray(129).also { it[0] = 1; it[1] = 6 },
            "block index too high" to of(GroupMessage.Score(1, 200, 1, 1, 1, false)),
            "more in target than usable" to of(GroupMessage.Score(1, 0, 2_000, 1_000, 1_500, false)),
            "more usable than elapsed" to of(GroupMessage.Score(1, 0, 1_000, 2_000, 0, false)),
            "name of 21 characters" to of(GroupMessage.Presence(1, "a".repeat(21), 0, ReadyChecks(), null, 0)),
            "name with a line break" to of(GroupMessage.Presence(1, "a\nb", 0, ReadyChecks(), null, 0)),
            "name of spaces" to of(GroupMessage.Presence(1, "  ", 0, ReadyChecks(), null, 0)),
            "name with a text direction override" to of(GroupMessage.Presence(1, "a\u202Eb", 0, ReadyChecks(), null, 0)),
            "name that is no UTF-8" to byteArrayOf(1, 1, 1, 1, 0xC0.toByte(), 0, 0, 0, 0),
            "one letter" to of(GroupMessage.Letters(1, MemberId("a"), "J", 0)),
            "three letters" to of(GroupMessage.Letters(1, MemberId("a"), "JOS", 0)),
            "letters that are not capitals" to of(GroupMessage.Letters(1, MemberId("a"), "jp", 0)),
            "letters that are a picture" to of(GroupMessage.Letters(1, MemberId("a"), "\uD83D\uDEA3", 0)),
            "a colour too many" to of(GroupMessage.Letters(1, MemberId("a"), "JP", 60)),
            "a leg too many" to of(GroupMessage.Progress(1, 8, 0, 0, false)),
            "further than any course" to of(GroupMessage.Progress(1, 0, 100_001, 0, false)),
            "later than any race" to of(GroupMessage.Progress(1, 0, 0, 14_400_001, false)),
            "a final that is neither yes nor no" to byteArrayOf(1, 9, 1, 0, 0, 0, 2),
            "a round too many" to of(GroupMessage.Round(1, 16, 0, 0, true)),
            "more points than there are" to of(GroupMessage.Round(1, 0, 1_000_001, 0, true)),
            "a longer run than there is" to of(GroupMessage.Round(1, 0, 0, 1_001, true)),
            "a round that is neither over nor not" to byteArrayOf(1, 10, 1, 0, 0, 0, 2),
            "a live figure too high" to of(GroupMessage.Live(1, 100_001, 0, false, false)),
            "a live score too high" to of(GroupMessage.Live(1, 0, 1_000_001, false, false)),
            "live flags that do not exist" to byteArrayOf(1, 11, 1, 0, 0, 4),
            "a step too many" to of(GroupMessage.Verdict(1, 100, 0, null)),
            "a verdict value too high" to of(GroupMessage.Verdict(1, 0, 1_001, null)),
            "a verdict about no member id" to byteArrayOf(1, 12, 1, 0, 0, 1, 0x2F),
            "a third team" to of(GroupMessage.Team(1, MemberId("a"), 2)),
            "number without an end" to byteArrayOf(1, 6) + ByteArray(12) { 0x80.toByte() },
        )
    }

    private class Scenario(val name: String) {
        private val relay = GroupRelay(MemberId("starter"))
        val steps = ArrayList<String>()
        var hex: (ByteArray) -> String = { "" }

        private fun deliveries(list: List<GroupRelay.Delivery>) =
            list.joinToString(", ", "[", "]") { "{\"to\": \"${it.to.value}\", \"from\": \"${it.from.value}\", \"hex\": \"${hex(it.bytes)}\"}" }

        fun join(member: String) {
            val result = relay.join(MemberId(member))
            steps += "{\"join\": \"$member\", \"expect\": ${result?.let(::deliveries) ?: "null"}}"
        }

        fun send(from: String, message: GroupMessage, now: Long = 1_000) {
            val bytes = GroupCodec.encode(message)
            val result = relay.receive(MemberId(from), bytes, now)
            steps += "{\"from\": \"$from\", \"now\": $now, \"hex\": \"${hex(bytes)}\", \"expect\": ${deliveries(result)}}"
        }
    }

    private fun scenario(name: String, run: Scenario.() -> Unit) = Scenario(name).also { it.hex = ::hex; it.run() }

    private fun presence(seq: Long, ack: Long = 0) = GroupMessage.Presence(seq, "n", 0, ReadyChecks(), null, ack)

    private fun score(seq: Long, block: Int) = GroupMessage.Score(seq, block, 1_000, 1_000, 500, false)

    private fun scenarios() = listOf(
        scenario("a group from lobby to end") {
            join("starter"); join("b")
            send("b", presence(1))
            send("starter", presence(1))
            send("b", GroupMessage.Ping(1, 5), now = 77)
            send("starter", GroupMessage.Start(2, 9_000, 42))
            send("b", presence(2))
            send("b", presence(3, ack = 2))
            join("c")
            send("c", presence(1))
            send("b", score(4, 0))
            send("b", score(3, 0))
            send("starter", GroupMessage.End(5, 20_000))
        },
        scenario("only the starter directs") {
            join("starter"); join("b"); join("c")
            send("b", GroupMessage.Start(1, 9_000, 42))
            send("b", GroupMessage.End(2, 1))
            send("b", GroupMessage.Remove(3, MemberId("c")))
            send("starter", GroupMessage.Remove(4, MemberId("starter")))
            send("b", GroupMessage.Pong(1, 2, 3, 4))
            send("nobody", presence(1))
        },
        scenario("a removed member is gone") {
            join("starter"); join("b"); join("c")
            send("c", presence(1))
            send("c", score(2, 0))
            send("starter", GroupMessage.Remove(3, MemberId("c")))
            send("c", presence(9))
            join("c")
            join("d")
            send("starter", presence(4))
        },
        scenario("only who is or was here can be removed") {
            join("starter"); join("b")
            send("starter", GroupMessage.Remove(1, MemberId("stranger")))
            join("stranger")
            send("starter", GroupMessage.Remove(2, MemberId("stranger")))
            send("starter", GroupMessage.Remove(3, MemberId("stranger")))
            join("stranger")
        },
        scenario("removals are capped") {
            join("starter")
            for (i in 0..GroupConfig.MAX_REMOVALS) {
                join("x$i")
                send("starter", GroupMessage.Remove(1L + i, MemberId("x$i")))
            }
            join("x${GroupConfig.MAX_REMOVALS}")
        },
        scenario("letters come from the starter and come back to them first") {
            join("starter"); join("b")
            send("b", presence(1))
            send("b", GroupMessage.Letters(2, MemberId("b"), "ZZ", 1))
            send("starter", presence(1))
            send("starter", GroupMessage.Letters(3, MemberId("starter"), "MA", 0))
            send("starter", GroupMessage.Letters(4, MemberId("b"), "SA", 1))
            send("starter", GroupMessage.Letters(5, MemberId("not-here-yet"), "TO", 2))
            join("c")
            join("starter")
        },
        scenario("letters are capped") {
            join("starter")
            for (i in 0..GroupConfig.MAX_LETTERS) send("starter", GroupMessage.Letters(1L + i, MemberId("x$i"), "AB", 0))
            send("starter", GroupMessage.Letters(1_000, MemberId("x0"), "CD", 0))
            join("b")
        },
        scenario("twenty members and no more") {
            join("starter")
            for (i in 1..19) join("m$i")
            join("one-too-many")
            join("m1")
        },
        scenario("places in a race: the newest of each leg, a finished leg stays finished") {
            fun place(seq: Long, leg: Int, dm: Int, final: Boolean = false) = GroupMessage.Progress(seq, leg, dm, 1_000, final)
            join("starter"); join("b")
            send("b", place(1, 0, 40), now = 1_000)
            send("b", place(3, 0, 80), now = 2_000)
            send("b", place(2, 0, 60), now = 2_100)
            send("b", place(4, 0, 10_000, final = true), now = 3_000)
            send("b", place(5, 0, 9_990), now = 3_100)
            send("b", place(6, 1, 10_040), now = 4_000)
            join("c")
            // with a heartbeat only what is finished is repeated, not a place that a newer one follows
            send("c", presence(1), now = 4_500)
            // b stopped in the second leg: after 5 s without anything newer that place is repeated as well
            send("c", presence(2), now = 8_999)
            send("c", presence(3), now = 9_000)
            send("starter", GroupMessage.Remove(1, MemberId("b")), now = 9_500)
            join("starter")
        },
        scenario("a racer who sends too many places is slowed, a finished leg always arrives") {
            fun place(seq: Long, final: Boolean = false) = GroupMessage.Progress(seq, 0, seq.toInt(), 1_000, final)
            join("starter"); join("b")
            for (i in 1L..7L) send("b", place(i), now = 1_000)
            send("b", place(8), now = 1_399)
            send("b", place(9), now = 1_800)
            send("b", place(10, final = true), now = 1_800)
        },
        scenario("points of rounds: the newest of each round, a finished round stays finished and is repeated") {
            fun points(seq: Long, round: Int, points: Int, final: Boolean = false) = GroupMessage.Round(seq, round, points, 0, final)
            join("starter"); join("b")
            send("b", points(1, 0, 1), now = 1_000)
            send("b", points(2, 0, 3), now = 2_000)
            send("b", points(3, 0, 6, final = true), now = 3_000)
            send("b", points(4, 0, 9), now = 4_000)
            send("b", points(5, 1, 1), now = 5_000)
            join("c")
            send("c", presence(1), now = 5_500)
            send("c", presence(2), now = 10_000)
            for (i in 6L..12L) send("b", points(i, 2, i.toInt()), now = 11_000)
        },
        scenario("live figures: the newest of each player, the last one stays, a flood is slowed") {
            fun live(seq: Long, value: Int, final: Boolean = false) = GroupMessage.Live(seq, value, 0, false, final)
            join("starter"); join("b")
            for (i in 1L..7L) send("b", live(i, i.toInt()), now = 1_000)
            send("b", live(3, 99), now = 5_000)
            send("b", live(10, 50, final = true), now = 5_000)
            send("b", live(11, 60), now = 6_000)
            join("c")
        },
        scenario("the starter decides; another only when the starter is quiet or gone, and the first decision stands") {
            join("starter"); join("b"); join("c")
            send("starter", presence(1), now = 1_000)
            send("b", GroupMessage.Verdict(5, 0, 1, null), now = 2_000)
            send("starter", GroupMessage.Verdict(9, 0, 0, null), now = 3_000)
            send("b", GroupMessage.Verdict(10, 1, 1, null), now = 12_999)
            send("b", GroupMessage.Verdict(11, 1, 1, null), now = 13_000)
            send("starter", GroupMessage.Verdict(12, 1, 0, null), now = 13_100)
            send("c", GroupMessage.Verdict(13, 2, 1, null), now = 13_200)
            send("starter", GroupMessage.Presence(14, "n", 0, ReadyChecks(), 500, 0), now = 14_000)
            send("c", GroupMessage.Verdict(15, 2, 4, MemberId("b")), now = 14_100)
            join("d")
            join("starter")
        },
        scenario("only the starter makes teams") {
            join("starter"); join("b")
            send("b", GroupMessage.Team(1, MemberId("b"), 1))
            send("starter", GroupMessage.Team(2, MemberId("b"), 0))
            send("starter", GroupMessage.Team(3, MemberId("b"), 1))
            send("starter", GroupMessage.Team(1, MemberId("b"), 0))
            join("c")
            join("starter")
        },
        scenario("once more: a new start forgets what belonged to the game before, the teams stay") {
            join("starter"); join("b")
            send("starter", GroupMessage.Team(10, MemberId("b"), 1))
            send("starter", GroupMessage.Start(100, 9_000, 42))
            send("b", GroupMessage.Live(200, 10, 0, false, true))
            send("b", GroupMessage.Verdict(201, 0, 1, null))
            send("b", GroupMessage.Round(202, 0, 5, 0, true))
            send("b", GroupMessage.Progress(203, 0, 100, 1_000, true))
            send("starter", GroupMessage.End(204, 20_000))
            send("starter", GroupMessage.Start(1_000, 90_000, 42))
            // late ones of the game before are dropped, those of the new one are not
            send("b", GroupMessage.Live(300, 10, 0, false, true), now = 2_000)
            send("b", GroupMessage.Verdict(301, 0, 1, null), now = 2_000)
            send("b", GroupMessage.Live(1_100, 20, 0, false, false), now = 2_000)
            send("b", GroupMessage.Verdict(1_101, 0, 0, null), now = 2_000)
            join("c")
        },
        scenario("repeats take turns") {
            join("starter"); join("b")
            for (i in 0..11) send("starter", score(10L + i, i))
            send("b", presence(1))
            send("b", presence(2))
            send("b", presence(3))
        },
    )

    private fun messagesFile(): String = buildString {
        appendLine("{")
        appendLine("  \"valid\": [")
        appendLine(valid.joinToString(",\n") { (name, m) -> "    {\"name\": ${text(name)}, \"hex\": \"${hex(GroupCodec.encode(m))}\", \"message\": ${json(m)}}" })
        appendLine("  ],")
        appendLine("  \"invalid\": [")
        appendLine(invalid().joinToString(",\n") { (name, bytes) -> "    {\"name\": ${text(name)}, \"hex\": \"${hex(bytes)}\"}" })
        appendLine("  ]")
        appendLine("}")
    }

    private fun relayFile(): String = buildString {
        appendLine("{")
        appendLine("  \"starter\": \"starter\",")
        appendLine("  \"scenarios\": [")
        appendLine(scenarios().joinToString(",\n") { s -> "    {\"name\": ${text(s.name)}, \"steps\": [\n      ${s.steps.joinToString(",\n      ")}\n    ]}" })
        appendLine("  ]")
        appendLine("}")
    }

    /** The draws of Bingo: the same on every phone and in every app version that plays it. */
    private fun bingoFile(): String = buildString {
        val games = listOf(
            Triple("a1b2c3d4e5f6a7b8c9d0e1f2", 3L, 1_798_000_010_000L),
            Triple("a1b2c3d4e5f6a7b8c9d0e1f2", 4L, 1_798_000_010_000L),
            Triple("0", 0L, 0L),
        )
        val draws = BingoLevel.entries.flatMap { level ->
            games.map { (group, seq, at) ->
                val rounds = BingoDraw.targets(level, group, seq, at).joinToString(", ", "[", "]") { "[${it.splitSec}, ${it.spm}]" }
                "    {\"level\": ${text(level.id)}, \"group\": ${text(group)}, \"startSeq\": $seq, \"startAtMs\": $at, \"rounds\": $rounds}"
            }
        }
        appendLine("{")
        appendLine("  \"draws\": [")
        appendLine(draws.joinToString(",\n"))
        appendLine("  ]")
        appendLine("}")
    }

    @Test
    fun theFixturesMatchTheCode() {
        valid.forEach { (name, m) -> assertEquals(m, GroupCodec.decode(GroupCodec.encode(m)), name) }
        invalid().forEach { (name, bytes) -> assertNull(GroupCodec.decode(bytes), name) }
        for ((file, content) in listOf("messages.json" to messagesFile(), "relay.json" to relayFile(), "bingo.json" to bingoFile())) {
            if (System.getenv("ERGOBUDDY_EXPORT_CONTRACTS") == "1") {
                File("build/group-fixtures").mkdirs()
                File("build/group-fixtures", file).writeText(content)
            } else {
                assertEquals(content, File(folder, file).readText(), "$file is out of date; see the note on this class")
            }
        }
    }
}
