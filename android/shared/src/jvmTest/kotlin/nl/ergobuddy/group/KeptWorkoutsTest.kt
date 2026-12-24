package nl.ergobuddy.group

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.workout.library.TargetSpec
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.storage.CustomWorkoutDao
import nl.ergobuddy.storage.CustomWorkoutEntity
import nl.ergobuddy.storage.CustomWorkoutRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class FakeWorkouts : CustomWorkoutDao {
    val rows = LinkedHashMap<String, CustomWorkoutEntity>()
    override fun observeAll(): Flow<List<CustomWorkoutEntity>> = flowOf(rows.values.toList())
    override suspend fun all() = rows.values.toList()
    override suspend fun get(id: String) = rows[id]
    override suspend fun upsert(workout: CustomWorkoutEntity) {
        rows[workout.id] = workout
    }
    override suspend fun delete(id: String) {
        rows.remove(id)
    }
    override suspend fun deleteOfAccount(id: String, accountId: String) {
        rows.remove(id)
    }
    override suspend fun deleteAll() = rows.clear()
}

internal class FakeText(var text: String? = null) : TextStore {
    override suspend fun load() = text
    override suspend fun save(text: String?) {
        this.text = text
    }
}

class KeptWorkoutsTest {
    private val dao = FakeWorkouts()
    private val store = FakeText()
    private val kept = KeptWorkouts(store, CustomWorkoutRepository(dao), { 42 })

    private fun block(kind: String, seconds: Int, target: String = "", strokes: String = "") =
        """{"type":"block","kind":"$kind","name":"Blok","length":{"type":"time","seconds":$seconds}$target$strokes}"""

    private fun document(steps: List<String>, name: String) =
        """{"schemaVersion":1,"name":"$name","category":"interval","description":"Van Mark","steps":[${steps.joinToString(",")}]}"""

    private fun document(name: String, seconds: Int = 300) = document(
        listOf(block("warmup", 600), block("interval", seconds, ""","target":{"type":"powerWatts","min":150,"max":170}""")), name,
    )

    private fun offer(document: String, name: String = "Marks piramide") = WorkoutOffer(KeptWorkouts.key(document), name, document, "Mark")

    @Test
    fun anUnknownWorkoutIsKeptAmongTheSharedOnesWithTheMakersName() = runTest {
        val offer = offer(document("Marks piramide"))
        assertNull(kept.offer(offer.key))
        kept.remember(offer)
        assertEquals(offer, kept.offer(offer.key))
        assertTrue(kept.keep(offer.key))
        val row = dao.rows.getValue(offer.key)
        assertEquals(CustomWorkoutEntity.SHARED, row.origin)
        assertEquals("Mark", row.sharedBy)
        assertEquals("Marks piramide", row.name)
        assertNull(row.accountId, "on this phone only")
        assertTrue("\"kind\":\"warmup\"" in row.document, "the whole workout, not the group's version of it")
        // twice does nothing
        assertNull(kept.offer(offer.key))
        assertFalse(kept.keep(offer.key))
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun whatThePhoneHasAlreadyIsNotOfferedAlsoUnderAnotherNameAndId() = runTest {
        dao.upsert(CustomWorkoutEntity("uuid", CustomWorkoutEntity.OWN, "Iets anders", null, null, 1, 1, document("Iets anders"), "account", null, 1))
        val offer = offer(document("Marks piramide"))
        kept.remember(offer)
        assertNull(kept.offer(offer.key))
        assertFalse(kept.keep(offer.key))
        assertEquals("account", dao.rows.values.single().accountId)
    }

    @Test
    fun aTakenNameGetsANumber() = runTest {
        dao.upsert(CustomWorkoutEntity("uuid", CustomWorkoutEntity.OWN, "Marks piramide", null, null, 1, 1, document("Marks piramide", 120), null, null, 1))
        val offer = offer(document("Marks piramide"))
        kept.remember(offer)
        assertTrue(kept.keep(offer.key))
        assertEquals("Marks piramide (2)", dao.rows.getValue(offer.key).name)
        assertTrue("\"Marks piramide (2)\"" in dao.rows.getValue(offer.key).document)
    }

    @Test
    fun aLibraryWorkoutCountsAsKnownUnderAnyIdAndName() = runTest {
        val template = assertNotNull(WorkoutLibrary.byId("tabata-roeien"))
        val steps = template.blocks.map { b ->
            val pct = b.target as? TargetSpec.PowerPctFtp
            val target = pct?.let { ""","target":{"type":"powerPctFtp","min":${it.minPct},"max":${it.maxPct}}""" }.orEmpty()
            val strokes = b.spmRange?.let { ""","strokeRate":{"min":${it.first},"max":${it.last}}""" }.orEmpty()
            block(b.kind.name.lowercase(), b.durationSec, target, strokes)
        }
        val copy = offer(document(steps, "Iets van Mark"))
        kept.remember(copy)
        assertNull(kept.offer(copy.key))
    }

    @Test
    fun onlyTheLastTrainingsAreRememberedAndAnUnreadableFileIsEmpty() = runTest {
        for (i in 1..25) kept.remember(offer(document("Workout $i", 60 + i * 10)))
        assertNull(kept.offer(KeptWorkouts.key(document("Workout 1", 70))))
        assertNotNull(kept.offer(KeptWorkouts.key(document("Workout 25", 310))))
        store.text = "rubbish"
        assertNull(kept.offer(KeptWorkouts.key(document("Workout 25", 310))))
    }
}
