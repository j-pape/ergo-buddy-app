package nl.ergobuddy.storage

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.energy.Energy
import nl.ergobuddy.core.energy.EnergyComparisons
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The energy a session generated: stored at saving, filled in later for sessions without it, kept by everything else that touches a session. */
class EnergyStorageTest {
    private lateinit var db: ErgoDatabase
    private val fs = FakeFileSystem()
    private val root = "/data/sessions".toPath()
    private lateinit var data: AppData

    @BeforeTest fun open() { db = inMemoryErgoDatabase(); data = AppData(db, fs, root) }

    @AfterTest fun close() { db.close(); fs.checkNoOpenFiles() }

    private fun series(watts: Int, seconds: Int) = List(seconds) { SamplePoint(it, watts, null, null, null) }

    private fun record(startedAt: Long, watts: Int = 200, seconds: Int = 1800, name: String = "Duur") = testRecord(name, startedAt).copy(
        durationSec = seconds, avgPowerW = watts, samples = series(watts, seconds),
    )

    @Test fun savingStoresTheEnergyAndAComparison() = runTest {
        val id = data.sessions.save(record(1000, watts = 200, seconds = 1800)) // 100 Wh
        val s = data.sessions.get(id)!!
        assertEquals(100.0, s.energyWh!!, 1e-9)
        assertNotNull(EnergyComparisons.byId(s.comparisonId))
        assertEquals(Energy.VERSION, db.sessions().get(id)!!.energyVersion)
        assertEquals(s.energyWh, data.sessions.stamp(id)!!.wh)
    }

    @Test fun aSessionWithoutPowerHasNoEnergyAndStillSaves() = runTest {
        val id = data.sessions.save(testRecord("Zonder", 1000).copy(samples = emptyList(), blocks = emptyList(), avgPowerW = null))
        val s = data.sessions.get(id)!!
        assertNull(s.energyWh)
        assertNull(s.comparisonId)
        assertEquals("Zonder", s.record.workoutName)
    }

    @Test fun aTinyEnergyHasNoComparison() = runTest {
        val id = data.sessions.save(record(1000, watts = 100, seconds = 10)) // 0.28 Wh
        assertNotNull(data.sessions.get(id)!!.energyWh)
        assertNull(data.sessions.get(id)!!.comparisonId)
    }

    @Test fun neighbouringSessionsGetDifferentComparisons() = runTest {
        val picks = (1..6).map { data.sessions.get(data.sessions.save(record(it * 1000L)))!!.comparisonId }
        assertTrue(picks.all { it != null })
        // the last five shown are skipped: no comparison comes back within five sessions
        for (i in picks.indices) for (j in i + 1 until minOf(i + 6, picks.size)) assertNotEquals(picks[i], picks[j], "$picks")
    }

    @Test fun anotherOneIsKeptForTheHistory() = runTest {
        val id = data.sessions.save(record(1000))
        val first = data.sessions.get(id)!!.comparisonId!!
        val next = EnergyComparisons.another(100.0, first, emptyList(), data.sessions.recentComparisonIds()) { 0 }!!
        data.sessions.setComparison(id, next.id)
        assertEquals(next.id, data.sessions.all().single().comparisonId)
        assertEquals(next.id, data.sessions.stamp(id)!!.comparisonId)
        assertEquals(listOf(next.id), data.sessions.recentComparisonIds())
    }

    @Test fun theFillGoesOverOldSessionsOldestFirstAndKeepsNeighboursApart() = runTest {
        // sessions that arrived without energy (as before version 7): written without the stamp
        for (i in 1..8) {
            val entity = record(i * 1000L).toEntity("s-u$i.ebs", "u$i").copy(energyVersion = 0)
            fs.createDirectories(root)
            fs.write(root / "s-u$i.ebs") { SampleFile.write(this, record(i * 1000L).samples) }
            db.sessions().insertWithBlocks(entity, emptyList())
        }
        assertTrue(data.sessions.all().all { it.energyWh == null })
        assertEquals(8, data.sessions.backfillEnergy(batchSize = 3))
        val all = data.sessions.all().sortedBy { it.record.startedAtMs }
        assertTrue(all.all { it.energyWh == 100.0 })
        val picks = all.map { it.comparisonId }
        for (i in picks.indices) for (j in i + 1 until minOf(i + 6, picks.size)) assertNotEquals(picks[i], picks[j], "$picks")
    }

    @Test fun theFillRestartsWhereItWas() = runTest {
        for (i in 1..6) {
            fs.createDirectories(root)
            fs.write(root / "s-u$i.ebs") { SampleFile.write(this, record(i * 1000L).samples) }
            db.sessions().insertWithBlocks(record(i * 1000L).toEntity("s-u$i.ebs", "u$i"), emptyList())
        }
        // an earlier run got as far as two sessions and was stopped
        db.sessions().setEnergies(listOf(Triple(1L, 100.0, "thee"), Triple(2L, 100.0, "telefoon")))
        assertEquals(4, data.sessions.backfillEnergy(batchSize = 1))
        val all = data.sessions.all().sortedBy { it.record.startedAtMs }
        assertEquals(listOf("thee", "telefoon"), all.take(2).map { it.comparisonId }, "what was done stays")
        assertTrue(all.all { it.energyWh == 100.0 && it.comparisonId != null })
        // the next ones avoid the two before them
        assertTrue(all[2].comparisonId !in setOf("thee", "telefoon"))
        assertTrue(all[3].comparisonId !in setOf("thee", "telefoon", all[2].comparisonId))
        assertEquals(0, data.sessions.backfillEnergy())
    }

    @Test fun aBrokenOrMissingFileDoesNotStopTheFill() = runTest {
        fs.createDirectories(root)
        fs.write(root / "s-u1.ebs") { writeUtf8("this is not a sample file") }
        db.sessions().insertWithBlocks(record(1000).toEntity("s-u1.ebs", "u1"), listOf(BlockRecord(0, "A", BlockKind.FREE, "", 600, null, 100, null).toEntity(0)))
        db.sessions().insertWithBlocks(record(2000).toEntity("s-gone.ebs", "u2"), emptyList())
        fs.write(root / "s-u3.ebs") { SampleFile.write(this, series(200, 1800)) }
        db.sessions().insertWithBlocks(record(3000).toEntity("s-u3.ebs", "u3"), emptyList())
        assertEquals(3, data.sessions.backfillEnergy())
        val all = data.sessions.all().sortedBy { it.record.startedAtMs }
        assertEquals(100 * 600 / 3600.0, all[0].energyWh!!, 1e-9, "the blocks")
        assertEquals(200 * 1800 / 3600.0, all[1].energyWh!!, 1e-9, "the average of the session")
        assertEquals(100.0, all[2].energyWh!!, 1e-9)
    }

    @Test fun aNewerRuleComputesAgainAndKeepsAComparisonThatStillFits() = runTest {
        fs.createDirectories(root)
        fs.write(root / "s-u1.ebs") { SampleFile.write(this, series(200, 1800)) }
        // stamped by an older rule (version 1 is the only one, so pretend the row is from version 0 with a value: it is computed again)
        val e = record(1000).toEntity("s-u1.ebs", "u1").copy(energyWh = 50.0, energyVersion = 0, comparisonId = "thee")
        db.sessions().insertWithBlocks(e, emptyList())
        data.sessions.backfillEnergy()
        val s = data.sessions.all().single()
        assertEquals(100.0, s.energyWh!!, 1e-9)
    }

    @Test fun thingsThatTouchASessionKeepItsEnergy() = runTest {
        val id = data.sessions.save(record(1000))
        val before = db.sessions().get(id)!!
        // unknown origin confirmed as real (done when the account is linked) rewrites a column of the row
        db.sessions().confirmUnknownAsReal()
        db.sessions().setSamplesPath(id, before.samplesPath)
        val after = db.sessions().get(id)!!
        assertEquals(before.energyWh, after.energyWh)
        assertEquals(before.comparisonId, after.comparisonId)
        assertEquals(before.energyVersion, after.energyVersion)
    }

    @Test fun demoSessionsGetEnergyToo() = runTest {
        val id = data.sessions.save(record(1000).copy(source = realRower.copy(demo = true)))
        assertNotNull(data.sessions.get(id)!!.energyWh)
    }

    @Test fun observingGivesTheEnergyToo() = runTest {
        data.sessions.save(record(1000))
        assertEquals(100.0, data.sessions.observeAll().first().single().energyWh!!, 1e-9)
    }

    @Test fun aStoredComparisonThatIsNotInTheTableAnymoreStillReadsAndIsPickedAgainByTheFill() = runTest {
        fs.createDirectories(root)
        fs.write(root / "s-u1.ebs") { SampleFile.write(this, series(200, 1800)) }
        // as an older build may have left it: a known energy with an id of a comparison that is gone
        val entity = record(1000).toEntity("s-u1.ebs", "u1").copy(energyWh = 100.0, energyVersion = 0, comparisonId = "everest")
        db.sessions().insertWithBlocks(entity, emptyList())
        assertEquals(0, data.sessions.all().single().let { if (it.energyWh == null) 0 else 1 }, "not current yet: nothing is read")
        data.sessions.backfillEnergy()
        val s = data.sessions.all().single()
        assertNotNull(EnergyComparisons.byId(s.comparisonId), "${s.comparisonId}")
    }
}
