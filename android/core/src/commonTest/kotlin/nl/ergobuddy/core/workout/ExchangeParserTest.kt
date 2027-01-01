package nl.ergobuddy.core.workout

import nl.ergobuddy.core.voice.VoicePack
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationEngine
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.voice.ClipLibrary
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.core.workout.exchange.ExchangeParser
import nl.ergobuddy.core.workout.exchange.ExchangeResult
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.TargetSpec
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExchangeParserTest {
    private fun block(name: String = "Blok", kind: String = "interval", seconds: Int = 60, target: String? = null) =
        """{"type":"block","name":"$name","kind":"$kind","length":{"type":"time","seconds":$seconds}""" + (target?.let { ""","target":$it""" } ?: "") + "}"

    private fun document(steps: String, version: Int = 1, extra: String = "") = """{"schemaVersion":$version,"name":"Mijn workout"$extra,"steps":[$steps]}"""

    private fun readable(json: String) = assertIs<ExchangeResult.Readable>(ExchangeParser.parse(json), json.take(200)).workout

    @Test fun repeatsAreExpandedAndWorkIsNumberedPerLevel() {
        val rest = block("Rust", "rest", 30)
        val inner = """{"type":"repeat","times":2,"steps":[${block("Sprint", seconds = 20)}],"restBetween":$rest}"""
        val w = readable(document("""{"type":"repeat","times":2,"steps":[$inner],"restBetween":$rest}"""))
        assertEquals(listOf("Sprint 1.1", "Rust", "Sprint 1.2", "Rust", "Sprint 2.1", "Rust", "Sprint 2.2"), w.blocks.map { it.name })
        assertTrue(w.blocks.all { it.shortCues }, "a fast series")
        assertTrue(readable(document(block(seconds = 20))).blocks.none { it.shortCues }, "a short block on its own is no series")
    }

    @Test fun everyKindOfTargetIsUnderstood() {
        val targets = mapOf(
            "powerPctFtp" to TargetSpec.PowerPctFtp(50, 60), "powerWatts" to TargetSpec.PowerWatts(50, 60), "splitPctFtp" to TargetSpec.SplitPctFtp(50, 60),
            "heartRatePctMax" to TargetSpec.HeartRatePctMax(50, 60), "strokeRate" to TargetSpec.StrokeRateRange(50, 60),
        )
        for ((type, spec) in targets) {
            assertEquals(spec, readable(document(block(target = """{"type":"$type","min":50,"max":60}"""))).blocks.single().target, type)
        }
        assertEquals(TargetSpec.Split(110, 120), readable(document(block(target = """{"type":"split","min":110,"max":120}"""))).blocks.single().target)
        assertEquals(TargetSpec.HeartRateZone(2, 3), readable(document(block(target = """{"type":"heartRateZone","min":2,"max":3}"""))).blocks.single().target)
    }

    @Test fun whatANewerWebsiteMadeAsksForAnUpdate() {
        for (json in listOf(
            document(block(), version = 2),
            document("""{"type":"surprise"}"""),
            document(block(kind = "sprintstart")),
            document(block(target = """{"type":"drag","min":1,"max":2}""")),
            document(block(), extra = ""","category":"klimmen""""),
        )) assertEquals(ExchangeResult.NeedsUpdate, ExchangeParser.parse(json), json)
    }

    @Test fun whatTheContractDoesNotAllowIsUnreadableAndNeverThrows() {
        val deep = (1..5).fold(block()) { inner, _ -> """{"type":"repeat","times":2,"steps":[$inner]}""" }
        val huge = """{"type":"repeat","times":50,"steps":[{"type":"repeat","times":50,"steps":[${block()}]}]}"""
        for (json in listOf(
            "", "nonsense", "[]", "{}", """{"schemaVersion":1,"name":"x","steps":[]}""", document(deep), document(huge),
            document(block(seconds = 0)), document(block(target = """{"type":"powerPctFtp","min":90,"max":80}""")),
            document(block(kind = "test", target = """{"type":"powerPctFtp","min":1,"max":2}""")),
        )) assertIs<ExchangeResult.Unreadable>(ExchangeParser.parse(json), json.take(200))
    }

    /** Names are free text. Whatever they are, the workout runs and every spoken line can be made; lines without clips go to the device voice. */
    @Test fun oddAndLongNamesDoNotBreakTheWorkoutOrTheCoach() {
        val names = listOf(
            "1234567890123456789012345678901234567890", "🚣‍♀️🔥", "漢字", "Line\\nbreak\\tand   spaces", "\\\"quoted\\\" <b>%s %1\$d</b>", "x".repeat(300),
            "a".repeat(79) + "🚣", "999999999999 x 30", "...",
        )
        val steps = names.joinToString(",") { block(it, seconds = 40, target = """{"type":"powerPctFtp","min":50,"max":60}""") }
        val series = """{"type":"repeat","times":3,"steps":[${block("9999999999999999999999", seconds = 1)}],"restBetween":${block("🔥", "rest", 1)}}"""
        val exchange = readable(document("$steps,$series"))
        assertTrue(exchange.blocks.all { it.name.length <= 80 + 6 && it.name.none { c -> c.isISOControl() } }, exchange.blocks.map { it.name }.toString())
        val context = ResolveContext(EffectiveFtp(200, false), HeartRateZones())
        val workout = Workout(exchange.name, exchange.templates(200).map { it.resolve(context) })

        val engine = WorkoutEngine(workout)
        val coach = MotivationEngine()
        engine.start(0)
        var spoken = 0
        var fallbacks = 0
        val recorded = ClipLibrary { it in VoiceTemplates.of(Language.DUTCH).requiredClips() }
        var t = 0L
        while (t < (workout.totalDurationSec + 30) * 1000L) {
            t += 500
            val state = engine.onSample(WorkoutSample(timeMs = t, powerW = 110.0, spm = 22.0))
            for (event in coach.onState(state, t)) {
                val utterance = VoiceTemplates.of(Language.DUTCH).compose(event, state, workout.blocks) ?: continue
                spoken++
                assertTrue(utterance.text.isNotBlank())
                if (utterance.clipsIn(recorded) == null) fallbacks++
            }
        }
        assertEquals(RunStatus.FINISHED, engine.onSample(WorkoutSample(timeMs = t + 1000)).status)
        assertTrue(spoken > names.size, "$spoken lines")
        assertTrue(fallbacks > 0, "an unrecorded name takes the whole sentence to the device voice")
        assertNull(VoicePack.slug("🔥").ifEmpty { null })
    }
}
