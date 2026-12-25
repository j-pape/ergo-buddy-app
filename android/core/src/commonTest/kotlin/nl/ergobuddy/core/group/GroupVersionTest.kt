package nl.ergobuddy.core.group

import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GroupVersionTest {
    private val context = ResolveContext(EffectiveFtp(200, estimated = false), HeartRateZones())
    private fun block(kind: BlockKind, seconds: Int) = Block(kind.name, kind, BlockDuration.Time(seconds), Target.Power(100, 200))
    private fun workout(vararg blocks: Block) = Workout("w", blocks.toList())

    @Test
    fun warmUpCooldownAndTheRestAtTheEdgesAreTakenOut() {
        val solo = workout(
            block(BlockKind.WARMUP, 600), block(BlockKind.REST, 60), block(BlockKind.INTERVAL, 240), block(BlockKind.REST, 120),
            block(BlockKind.INTERVAL, 240), block(BlockKind.REST, 90), block(BlockKind.COOLDOWN, 300),
        )
        val group = assertNotNull(solo.groupVersion())
        assertEquals(listOf(BlockKind.INTERVAL, BlockKind.REST, BlockKind.INTERVAL), group.blocks.map { it.kind })
        assertEquals(600, group.totalDurationSec)
        assertEquals(7, solo.blocks.size, "the solo workout is not changed")
        assertEquals(group.blocks.size, GroupWorkout.of(solo).blocks.size)
        assertTrue(GroupWorkout.of(solo).warmUpFirst)
    }

    @Test
    fun onlyWarmUpIsRefused() {
        val solo = workout(block(BlockKind.WARMUP, 600), block(BlockKind.REST, 60), block(BlockKind.COOLDOWN, 300))
        assertNull(solo.groupVersion())
        assertEquals(GroupRefusal.EMPTY, GroupWorkout.of(solo).refusal)
    }

    @Test
    fun theLightRestTargetOfAPhoneDoesNotChangeTheFingerprint() {
        val with = GroupWorkout.of(workout(block(BlockKind.INTERVAL, 240), block(BlockKind.REST, 120), block(BlockKind.INTERVAL, 240)))
        val without = GroupWorkout.of(
            workout(block(BlockKind.INTERVAL, 240), Block("Rust", BlockKind.REST, BlockDuration.Time(120)), block(BlockKind.INTERVAL, 240)),
        )
        assertEquals(with.fingerprint, without.fingerprint)
    }

    @Test
    fun everyLibraryWorkoutStartsAndEndsWithARealBlock() {
        val work = setOf(BlockKind.INTERVAL, BlockKind.FREE, BlockKind.TEST)
        for (template in WorkoutLibrary.all) {
            val offer = GroupLibrary.offer(template, context)
            val scored = offer.shape.blocks.count { it.scored }
            println("GROUP|${template.id}|${template.category}|${offer.totalSec / 60}:${offer.totalSec % 60}|${offer.blocks.size}|$scored|${offer.refusal ?: "ok"}")
            if (offer.refusal != null) continue
            assertTrue(offer.blocks.first().kind in work, "${template.id} starts with ${offer.blocks.first().kind}")
            assertTrue(offer.blocks.last().kind in work, "${template.id} ends with ${offer.blocks.last().kind}")
            assertTrue(offer.blocks.none { it.kind == BlockKind.WARMUP || it.kind == BlockKind.COOLDOWN }, template.id)
            assertEquals(offer.totalSec * 1000L, offer.shape.totalMs, template.id)
            val solo = template.resolve(context)
            val removed = solo.blocks.size - offer.blocks.size
            assertTrue(removed >= 1 && offer.totalSec < solo.totalDurationSec, template.id)
        }
    }

    @Test
    fun noTemplateHasAScoredFirstWarmUpOrLastCooldown() {
        for (template in WorkoutLibrary.all) {
            val first = template.blocks.first()
            val last = template.blocks.last()
            // a cool-down or warm-up of the library is marked as such, so it is taken out
            if (first.name == "Warming-up" || first.name == "Inroeien") assertEquals(BlockKind.WARMUP, first.kind, template.id)
            if (last.name == "Cooldown" || last.name == "Uitroeien") assertEquals(BlockKind.COOLDOWN, last.kind, template.id)
            assertEquals(BlockKind.WARMUP, first.kind, "${template.id} has no warm-up as first block")
            assertEquals(BlockKind.COOLDOWN, last.kind, "${template.id} has no cool-down as last block")
        }
    }

    @Test
    fun testsAreNotForAGroupAndRecoveryAndTechniqueAre() {
        val tests = WorkoutLibrary.all.filter { it.category == WorkoutCategory.TEST }
        assertEquals(2, tests.size)
        tests.forEach { assertEquals(GroupRefusal.TEST_WORKOUT, GroupLibrary.offer(it, context).refusal, it.id) }
        listOf("losroeien-15", "herstelroeien-20", "techniek-laag-tempo").forEach {
            assertNull(GroupLibrary.offer(WorkoutLibrary.byId(it)!!, context).refusal, it)
        }
    }

    @Test
    fun theDurationFilterWorksOnTheTimeInTheGroup() {
        val short = GroupLibrary.offers(context, DurationFilter.UP_TO_30)
        assertTrue(short.all { it.totalSec <= 30 * 60 && it.refusal == null })
        // 3 x 10 minutes of work with two rests is 34 minutes: without warm-up and cool-down, but still too long
        assertTrue(short.none { it.template.id == "duurtraining-3x10" })
        // 43 minutes on its own, 30 in the group
        val tempo = short.first { it.template.id == "tempotraining-4x6" }
        assertEquals(30 * 60, tempo.totalSec)
        assertTrue(tempo.template.totalDurationSec > 30 * 60)
        assertTrue(GroupLibrary.offers(context).none { it.template.openEnded || it.template.isDistanceBased })
    }

    @Test
    fun theDurationRangesShowEveryGroupWorkoutOnceAndAnEmptyRangeIsJustEmpty() {
        val all = GroupLibrary.offers(context).map { it.template.id }
        val perRange = DurationFilter.RANGES.map { f -> GroupLibrary.offers(context, f).map { it.template.id } }
        assertEquals(all.sorted(), perRange.flatten().sorted())
        // a range that happens to be empty gives an empty list: the screens then show their "niets gevonden" card, not a broken list
        assertTrue(perRange.all { it.size <= all.size })
    }
}
