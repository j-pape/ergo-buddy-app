package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.motivation.MotivationConfig
import nl.ergobuddy.core.motivation.MotivationEngine
import nl.ergobuddy.core.motivation.MotivationEvent
import nl.ergobuddy.core.motivation.MotivationPriority
import nl.ergobuddy.core.motivation.MotivationType
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.DemoWorkouts
import nl.ergobuddy.core.workout.EngineConfig
import nl.ergobuddy.core.workout.RunStatus
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.WorkoutEngine
import nl.ergobuddy.core.workout.WorkoutSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceTemplatesTest {
    private val required = VoiceTemplates.of(Language.DUTCH).requiredClips()
    private val library = ClipLibrary { it in required }
    private val blocks = DemoWorkouts.pyramid.blocks

    private fun stateAt(power: Double, split: Double?, hr: Double, blockIndex: Int): nl.ergobuddy.core.workout.WorkoutState {
        val engine = WorkoutEngine(DemoWorkouts.pyramid, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val target = blocks.take(blockIndex).sumOf { it.durationSec } + 120
        engine.start(0)
        var last = engine.tick(0)
        for (t in 1..target) last = engine.onSample(WorkoutSample(t * 1000L, power, 22.0, hr, strokeCount = t)) // the split follows from the power
        return last
    }

    private fun event(type: MotivationType, variant: Int, block: Int, params: Map<String, Int> = emptyMap()) =
        MotivationEvent(type, "${type.name.lowercase()}_$variant", MotivationPriority.NORMAL, block, params)

    @Test
    fun numberWords() {
        assertEquals("nul", DutchNumbers.words(0))
        assertEquals("één", DutchNumbers.words(1))
        assertEquals("zestien", DutchNumbers.words(16))
        assertEquals("eenentwintig", DutchNumbers.words(21))
        assertEquals("tweeëntwintig", DutchNumbers.words(22))
        assertEquals("drieëntwintig", DutchNumbers.words(23))
        assertEquals("vierentwintig", DutchNumbers.words(24))
        assertEquals("negenennegentig", DutchNumbers.words(99))
        assertEquals("honderd", DutchNumbers.words(100))
        assertEquals("honderdeen", DutchNumbers.words(101))
        assertEquals("honderdtien", DutchNumbers.words(110))
        assertEquals("tweehonderddertig", DutchNumbers.words(230))
        assertEquals("driehonderdeenentwintig", DutchNumbers.words(321))
        assertEquals("1000", DutchNumbers.words(1000))
    }

    @Test
    fun slugs() {
        assertEquals("drempel_een", VoicePack.slug("Drempel één"))
        assertEquals("warming_up", VoicePack.slug("Warming-up"))
        assertEquals("een", VoicePack.slug("Eén."))
    }

    @Test
    fun clipIdsAreUniqueAndTextsDiffer() {
        val clips = VoiceTemplates.of(Language.DUTCH).requiredClips()
        assertTrue(clips.size > 500, "clips ${clips.size}")
        // ids unique by construction (map); no two ids with the same text
        assertEquals(clips.size, clips.values.toSet().size)
        assertTrue(clips.keys.all { Regex("[a-z0-9_]+").matches(it) })
    }

    @Test
    fun blockStartForEveryBlockAndVariantResolvesToClips() {
        for ((i, b) in blocks.withIndex()) for (v in 0..2) {
            val u = assertNotNull(VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, v, i), stateAt(200.0, 112.0, 140.0, i), blocks), "block $i v$v")
            assertNotNull(u.clipsIn(library), "block ${b.name} v$v: ${u.text} -> ${u.segs}")
        }
    }

    @Test
    fun blockStartSentenceAndClips() {
        val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 1), stateAt(200.0, 112.0, 140.0, 1), blocks)!!
        assertEquals("Blok twee, Drempel één. vier minuten tussen tweehonderdtien en tweehonderddertig watt.", u.text)
        assertEquals(listOf("bn_2_drempel_een", "m_4", "tp_210", "ep_230"), u.clipIds)
    }

    @Test
    fun targetPhrasesForHeartRateAndSplit() {
        val split = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 5), stateAt(200.0, 112.0, 140.0, 5), blocks)!!
        assertEquals("Blok zes, Tempo. vier minuten met een split tussen één vijftig en één vierenvijftig", split.text.removeSuffix("."))
        val hr = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 7), stateAt(200.0, 112.0, 140.0, 7), blocks)!!
        assertTrue(hr.text.contains("met je hartslag tussen honderdveertig en honderdvijftig"))
        assertEquals("Blok negen, Cooldown. vijf minuten tussen tachtig en honderdtien watt.", VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 8), stateAt(100.0, 150.0, 120.0, 8), blocks)!!.text)
    }

    @Test
    fun restBlockHasNoTarget() {
        val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 2), stateAt(60.0, null, 120.0, 2), blocks)!!
        assertEquals("Blok drie, Rust. twee minuten", u.text.removeSuffix("."))
    }

    @Test
    fun fixedLinesAndCountdown() {
        for (type in listOf(MotivationType.HALFWAY, MotivationType.LAST_10_SECONDS, MotivationType.BACK_IN_RANGE, MotivationType.WORKOUT_DONE)) for (v in 0..2) {
            val u = VoiceTemplates.of(Language.DUTCH).compose(event(type, v, 0), stateAt(200.0, 112.0, 140.0, 0), blocks)!!
            assertNotNull(u.clipsIn(library), u.text)
            assertEquals(1, u.segs.size)
        }
        val c = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.COUNTDOWN, 0, 0, mapOf("seconds" to 3)), stateAt(200.0, 112.0, 140.0, 0), blocks)!!
        assertEquals("Drie.", c.text)
        assertEquals(listOf("t_drie"), c.clipIds)
        assertEquals("Eén.", VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.COUNTDOWN, 0, 0, mapOf("seconds" to 1)), stateAt(200.0, 112.0, 140.0, 0), blocks)!!.text)
    }

    @Test
    fun halfwayHasFourRecordedLines() {
        assertEquals(4, MotivationConfig().variants[MotivationType.HALFWAY])
        val lines = (0..3).map { v ->
            val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.HALFWAY, v, 0), stateAt(200.0, 112.0, 140.0, 0), blocks)!!
            assertEquals(1, assertNotNull(u.clipsIn(library), u.text).size, "one whole clip: ${u.text}")
            u.text
        }
        assertEquals(
            setOf("Halverwege, goed bezig!", "Halverwege, lekker bezig!", "De helft zit erop. Blijf lekker doorgaan!", "Halverwege dit blok. Sterk bezig!"),
            lines.toSet(),
        )
    }

    @Test
    fun nextBlockPreviewUsesTheNextName() {
        for (v in 0..2) {
            val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.NEXT_BLOCK_PREVIEW, v, 1, mapOf("next_block" to 2)), stateAt(200.0, 112.0, 140.0, 1), blocks)!!
            assertTrue(u.text.endsWith("Rust."), u.text)
            assertNotNull(u.clipsIn(library))
        }
    }

    @Test
    fun deviationsInRealisticRangesResolve() {
        // power too high / too low in block 1, split in block 5, heart rate in block 7
        val cases = listOf(
            Triple(1, 246.0 to 112.0, 164.0), Triple(1, 150.0 to 112.0, 164.0),
            Triple(5, 181.0 to 117.0, 152.0), Triple(5, 300.0 to 105.0, 152.0),
            Triple(7, 165.0 to 122.0, 134.0), Triple(7, 165.0 to 122.0, 170.0),
        )
        for ((block, pw, hr) in cases) {
            val st = stateAt(pw.first, pw.second, hr, block)
            val ts = st.target!!
            val type = if (ts.status == nl.ergobuddy.core.workout.TargetStatus.TOO_LOW) MotivationType.WENT_OUT_OF_RANGE_LOW else MotivationType.WENT_OUT_OF_RANGE_HIGH
            for (v in 0..2) {
                val u = VoiceTemplates.of(Language.DUTCH).compose(event(type, v, block), st, blocks)!!
                assertNotNull(u.clipsIn(library), "${u.text} ${u.segs}")
            }
        }
    }

    @Test
    fun deviationUnitsAndSingular() {
        val st = stateAt(246.0, 112.0, 164.0, 1)
        val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.WENT_OUT_OF_RANGE_HIGH, 0, 1), st, blocks)!!
        assertEquals("Rustiger aan, je zit zestien watt boven de zone.", u.text)
    }

    @Test
    fun rangeFeedbackWithoutDeviationSaysNothing() {
        val st = stateAt(220.0, 112.0, 164.0, 1) // in range
        assertNull(VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.WENT_OUT_OF_RANGE_LOW, 0, 1), st, blocks))
    }

    @Test
    fun numbersAbove400FallBackToTheDeviceVoice() {
        val big = Workout("w", listOf(Block("Sprint", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(380, 450))))
        val engine = WorkoutEngine(big, EngineConfig(waitForFirstStroke = false))
        engine.start(0)
        val st = engine.onSample(WorkoutSample(1000, 400.0, 100.0, 30.0, 150.0, strokeCount = 1))
        val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 0), st, big.blocks)!!
        assertTrue(u.text.contains("vierhonderdvijftig"))
        assertNull(u.clipIds)
        assertNull(u.clipsIn(library))
    }

    @Test
    fun unknownBlockNameFallsBack() {
        val custom = Workout("w", listOf(Block("Mijn eigen blok", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(100, 120))))
        val engine = WorkoutEngine(custom)
        val st = engine.start(0)
        val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 0), st, custom.blocks)!!
        assertNotNull(u.clipIds) // ids exist...
        assertNull(u.clipsIn(library)) // ...but not in the library: whole sentence goes to the device voice
    }

    @Test
    fun commonPatternsUseFewJoins() {
        // block start with a power range on the 5 W grid: block+name, duration, range from, range to = 4 clips instead of 8
        val u = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 1), stateAt(200.0, 112.0, 140.0, 1), blocks)!!
        assertEquals(4, u.segs.size)
        // heart rate range on the grid
        val hr = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 7), stateAt(200.0, 112.0, 140.0, 7), blocks)!!
        assertEquals(listOf("bn_8_duur", "m_6", "th_140", "eh_150"), hr.clipIds)
        // deviation as one clip
        val dev = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.WENT_OUT_OF_RANGE_HIGH, 0, 1), stateAt(246.0, 112.0, 164.0, 1), blocks)!!
        assertEquals(listOf("t_rustiger_aan_je_zit", "dv_watt_boven_de_zone_16"), dev.clipIds)
        // off the grid or block number above 10: back to the small pieces (still the same voice)
        val odd = Workout("w", List(11) { Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(60), Target.Power(213, 228)) })
        val u2 = VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 10), WorkoutEngine(odd).start(0), odd.blocks)!!
        assertEquals(listOf("blok_11", "b_duur", "m_1", "t_tussen", "n_213", "t_en", "n_228", "t_watt"), u2.clipIds)
    }

    @Test
    fun longDurationsAndOddSeconds() {
        fun u(sec: Int, p: Int = 0): Utterance {
            val w = Workout("w", listOf(Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(sec))))
            return VoiceTemplates.of(Language.DUTCH).compose(event(MotivationType.BLOCK_START, 0, 0), WorkoutEngine(w).start(0), w.blocks)!!
        }
        assertEquals(listOf("bn_1_duur", "m_4", "n_30"), u(270).clipIds)
        assertEquals(listOf("bn_1_duur", "s_45"), u(45).clipIds)
        assertEquals(listOf("bn_1_duur", "m_1"), u(60).clipIds)
        assertNull(u(61 * 60).clipIds)
    }

    @Test
    fun everyEventTheEngineProducesInADemoRunIsSpeakable() {
        val workout = DemoWorkouts.pyramid
        val engine = WorkoutEngine(workout, EngineConfig(waitForFirstStroke = false, autoPauseMs = 1_000_000))
        val motivation = MotivationEngine(MotivationConfig(minIntervalMs = 0, maxLowPerBlock = 100))
        engine.start(0)
        var spoken = 0
        // wobbling power so the range feedback fires too
        for (t in 1..2040) {
            val p = when (workout.blocks[engine.tick(t * 1000L - 1).blockIndex].target) {
                is Target.Power -> if ((t / 40) % 2 == 0) 220.0 else 150.0
                else -> 150.0
            }
            val st = engine.onSample(WorkoutSample(t * 1000L, p, 118.0, 22.0, 150.0, strokeCount = t))
            for (ev in motivation.onState(st, t * 1000L)) {
                val u = VoiceTemplates.of(Language.DUTCH).compose(ev, st, workout.blocks)
                if (u != null) {
                    spoken++
                    assertNotNull(u.clipsIn(library), "${ev.key}: ${u.text} ${u.segs}")
                }
            }
            if (st.status == RunStatus.FINISHED) break
        }
        assertTrue(spoken > 40, "spoken $spoken")
    }
}
