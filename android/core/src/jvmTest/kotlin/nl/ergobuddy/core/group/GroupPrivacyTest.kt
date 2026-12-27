package nl.ergobuddy.core.group

import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

/** What can leave a phone is exactly this. A new message or field makes this test fail on purpose: check first that it may leave the phone. */
class GroupPrivacyTest {
    private fun fields(type: Class<*>): Map<String, String> =
        type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.associate { it.name to it.type.simpleName }

    /** One line per message; the `when` does not compile when a message type is added. */
    private fun allowed(message: GroupMessage): Map<String, String> = when (message) {
        is GroupMessage.Presence -> mapOf(
            "seq" to "long", "name" to "String", "joinedAtMs" to "long", "checks" to "ReadyChecks", "leftAtMs" to "Long", "ackStartSeq" to "long",
        )
        is GroupMessage.Start -> mapOf("seq" to "long", "startAtMs" to "Long", "workoutFingerprint" to "long")
        is GroupMessage.Score -> mapOf(
            "seq" to "long", "blockIndex" to "int", "elapsedMs" to "long", "usableMs" to "long", "inTargetMs" to "long", "final" to "boolean",
        )
        // metres and time on the course, nothing of the body and no watts
        is GroupMessage.Progress -> mapOf("seq" to "long", "leg" to "int", "distanceDm" to "int", "elapsedMs" to "long", "final" to "boolean")
        // points of a game: for Slingshot the watts of a finished round added up, for Bingo points and the run of bingos
        is GroupMessage.Round -> mapOf("seq" to "long", "round" to "int", "points" to "int", "streak" to "int", "final" to "boolean")
        // one figure and a score of a live game (GroupLive keeps them within the approved sentence of each game), and whether they still play
        is GroupMessage.Live -> mapOf("seq" to "long", "value" to "int", "score" to "int", "out" to "boolean", "final" to "boolean")
        // a shared decision: who won a round, or who falls
        is GroupMessage.Verdict -> mapOf("seq" to "long", "step" to "int", "value" to "int", "target" to "MemberId")
        is GroupMessage.Team -> mapOf("seq" to "long", "target" to "MemberId", "team" to "int")
        // MemberId is a value of at most 32 characters
        is GroupMessage.Remove -> mapOf("seq" to "long", "target" to "MemberId")
        // two letters made of the name, which the others have already, and a colour number
        is GroupMessage.Letters -> mapOf("seq" to "long", "target" to "MemberId", "letters" to "String", "slot" to "int")
        is GroupMessage.End -> mapOf("seq" to "long", "endAtMs" to "long")
        is GroupMessage.Ping -> mapOf("id" to "long", "t0" to "long")
        is GroupMessage.Pong -> mapOf("id" to "long", "t0" to "long", "t1" to "long", "t2" to "long")
    }

    private val one = listOf(
        GroupMessage.Presence(1, "a", 1, ReadyChecks(), null, 0),
        GroupMessage.Start(1, null, 0),
        GroupMessage.Score(1, 0, 1, 1, 1, false),
        GroupMessage.Remove(1, MemberId("a")),
        GroupMessage.Letters(1, MemberId("a"), "AB", 0),
        GroupMessage.End(1, 1),
        GroupMessage.Ping(1, 1),
        GroupMessage.Pong(1, 1, 1, 1),
        GroupMessage.Progress(1, 0, 1, 1, false),
        GroupMessage.Round(1, 0, 1, 0, true),
        GroupMessage.Live(1, 1, 0, false, false),
        GroupMessage.Verdict(1, 0, 1, MemberId("a")),
        GroupMessage.Team(1, MemberId("a"), 1),
    )

    @Test
    fun messagesCarryExactlyTheseFields() {
        one.forEach { assertEquals(allowed(it), fields(it.javaClass), it.javaClass.simpleName) }
        assertEquals(
            mapOf("workoutReceived" to "boolean", "clockOk" to "boolean", "rowerConnected" to "boolean", "strokeSeen" to "boolean"),
            fields(ReadyChecks::class.java),
        )
    }

    @Test
    fun nothingElseCanBeEncodedOrDecoded() {
        // the codec takes a GroupMessage and nothing else, and every type byte it accepts is one of the messages above
        val accepted = (0..255).filter { type -> (0..40).any { length -> GroupCodec.decode(byteArrayOf(1, type.toByte()) + ByteArray(length)) != null } }
        val known = one.map { GroupCodec.encode(it)[1].toInt() }
        assertEquals(true, known.containsAll(accepted), "accepted $accepted")
        val encoders = GroupCodec::class.java.declaredMethods.filter { it.name == "encode" }
        assertEquals(listOf(listOf(GroupMessage::class.java)), encoders.map { it.parameterTypes.toList() })
        assertEquals(one.size, GroupMessage::class.java.declaredClasses.count { GroupMessage::class.java.isAssignableFrom(it) })
    }
}
