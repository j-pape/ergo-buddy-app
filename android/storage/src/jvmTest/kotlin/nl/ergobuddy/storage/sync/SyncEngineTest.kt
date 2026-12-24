package nl.ergobuddy.storage.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import kotlin.uuid.Uuid
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.CustomWorkoutEntity
import nl.ergobuddy.storage.ErgoDatabase
import nl.ergobuddy.storage.SyncAccountEntity
import nl.ergobuddy.storage.SyncKind
import nl.ergobuddy.storage.SyncState
import nl.ergobuddy.storage.inMemoryErgoDatabase
import nl.ergobuddy.storage.testProfile
import nl.ergobuddy.storage.testRecord
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncEngineTest {
    private lateinit var db: ErgoDatabase
    private val fs = FakeFileSystem()
    private val server = FakeSyncServer()
    private val tokens = MemoryTokenStore()
    private var now = 1_800_000_000_000
    private var appVersion = "1.0"

    private val data by lazy { AppData(db, fs, "/data/sessions".toPath(), tokens) }

    /** A new engine each time, as after a restart of the process. */
    private fun engine() = SyncEngine(db, data.sessions, server, tokens, DeviceInfo("Pixel 8", "android", appVersion), clock = { now })

    @BeforeTest fun open() { db = inMemoryErgoDatabase() }

    @AfterTest fun close() { db.close(); fs.checkNoOpenFiles() }

    private suspend fun link(accountId: String = "acc-1") {
        assertEquals(LinkResult.Linked("Account $accountId"), engine().link(server.newCode(accountId)))
    }

    private suspend fun save(name: String = "Drempel", startedAt: Long = 1_798_000_000_000, source: RecordingSource? = nl.ergobuddy.storage.realRower): String {
        val id = data.sessions.save(testRecord(name, startedAt, source))
        return db.sessions().get(id)!!.uuid
    }

    private suspend fun localId(uuid: String) = db.sessions().byUuid(uuid)!!.id

    private fun workout(id: String, version: Int = 1, origin: String = "own") =
        RemoteChange.Workout(id, origin, version, "Mijn $id", "interval", if (origin == "shared") "Jos" else null, 1, "{\"schemaVersion\":1}")

    private suspend fun sync(force: Boolean = false): SyncResult.Done = assertIs<SyncResult.Done>(engine().sync(force))

    @Test fun nothingHappensWithoutALink() = runTest {
        save()
        assertEquals(SyncResult.NotLinked, engine().sync())
        assertTrue(server.log.isEmpty())
    }

    @Test fun linkCodesAreReadFromTheTypedCodeAndTheQrCodeOfOurSiteOnly() {
        assertEquals("48291573", parseLinkCode(" 4829-1573 "))
        assertEquals("48291573", parseLinkCode("4829 1573"))
        assertEquals("48291573", parseLinkCode("https://ergo-buddy.nl/koppel#code=48291573"))
        assertNull(parseLinkCode("https://evil.example/koppel#code=48291573"))
        assertNull(parseLinkCode("https://ergo-buddy.nl.evil.example/koppel#code=48291573"))
        assertNull(parseLinkCode("4829157"))
        assertNull(parseLinkCode("4829157a"))
    }

    @Test fun linkingStoresTheTokenOutsideTheDatabaseAndSendsNothingYet() = runTest {
        save()
        assertEquals(LinkResult.InvalidCode, engine().link("12"))
        assertEquals(LinkResult.CodeRejected, engine().link("00000000"))
        server.fail(Op.LINK, Fault.Answer(429, "rate_limited", 60))
        assertEquals(LinkResult.TooManyAttempts(60), engine().link("00000000"))
        link()
        assertEquals("token-1", tokens.token)
        assertEquals(SyncAccountEntity.LINKED, db.sync().account()?.status)
        assertTrue(Op.PUT_SESSION !in server.log)
        val code = server.newCode()
        link()
        assertEquals(1, server.tokens.size, "linking again replaces the token of this installation: $code")
    }

    @Test fun aLostLinkResponseIsSolvedWithANewCode() = runTest {
        server.fail(Op.LINK, Fault.Answer(null, applied = true))
        assertEquals(LinkResult.Unavailable, engine().link(server.newCode()))
        assertNull(tokens.token)
        link()
        assertEquals(1, server.tokens.size)
    }

    @Test fun theFirstSyncSendsRealSessionsProfileAndFavouritesAndReceivesWorkouts() = runTest {
        data.profile.save(testProfile)
        data.favorites.set("pyramide-4x4", true, now)
        val real = save("echt", 1)
        save("demo", 2, nl.ergobuddy.storage.realRower.copy(demo = true))
        save("onbekend", 3, null)
        server.account().publish(workout("w1"))
        server.account().publish(workout("w2", origin = "shared"))
        server.account().publish(RemoteChange.Favorite("duur-45", true))
        server.account().publish(RemoteChange.Unknown)
        link()

        assertEquals(SyncResult.Done(sent = 3, deleted = 0, received = 3, rejected = 0), sync())

        assertEquals(setOf(real), server.account().sessions.keys, "no demo and no session of unknown origin")
        val upload = server.account().sessions.getValue(real)
        assertEquals("echt", upload.workoutName)
        assertEquals(20, upload.series?.t?.size)
        assertEquals(listOf<Int?>(120, 120, 120, null), upload.series?.heartRate?.take(4))
        assertEquals("FTMS_ROWER", upload.machine)
        assertEquals(125, upload.avgSplitS, "split from the average power of 180 W")
        assertEquals(200, server.account().profile?.ftpW)
        assertEquals(setOf("pyramide-4x4", "duur-45"), server.account().favorites)
        assertEquals(setOf("pyramide-4x4", "duur-45"), data.favorites.ids())
        assertEquals(listOf(CustomWorkoutEntity.OWN, CustomWorkoutEntity.SHARED), data.workouts.all().map { it.origin })

        val before = server.log.size
        assertEquals(SyncResult.Done(0, 0, 0, 0), sync())
        assertEquals(listOf(Op.CHANGES), server.log.drop(before), "nothing is sent twice")
    }

    @Test fun sessionsOfUnknownOriginAreSentOnlyAfterTheUserSaysTheyAreReal() = runTest {
        val old = save(source = null)
        link()
        sync()
        assertTrue(server.account().sessions.isEmpty())
        db.sessions().confirmUnknownAsReal()
        sync()
        assertEquals(setOf(old), server.account().sessions.keys)
    }

    @Test fun aWorkoutIsReceivedInPagesAndTheCursorSurvivesADeathHalfway() = runTest {
        server.pageLimit = 1
        repeat(3) { server.account().publish(workout("w$it")) }
        link()
        server.fail(Op.CHANGES, null, Fault.Death(applied = false))
        assertFailsWith<CancellationException> { engine().sync() }
        assertEquals(listOf("w0"), data.workouts.all().map { it.id })
        assertEquals("1", db.sync().account()?.cursor)
        assertEquals(2, sync().received)
        assertEquals(listOf("w0", "w1", "w2"), data.workouts.all().map { it.id })
    }

    /** Every kind of request fails in every way, with and without the server having done the work; in the end both sides are the same. */
    @Test fun aFailureAtEveryStepEndsInTheSameState() = runTest {
        val faults = listOf(
            Fault.Answer(null), Fault.Answer(null, applied = true), Fault.Answer(500, "server_error"), Fault.Answer(503, applied = true),
            Fault.Answer(429, "rate_limited", 120), Fault.Answer(404), Fault.Answer(401), Fault.Death(false), Fault.Death(true),
        )
        link()
        var round = 0
        for (op in listOf(Op.CHANGES, Op.PUT_FAVORITES, Op.PUT_PROFILE, Op.DELETE_SESSION, Op.PUT_SESSION)) {
            for (fault in faults) {
                round++
                data.profile.save(testProfile.copy(ftpW = 150 + round))
                data.favorites.set("fav-$round", true, now)
                val doomed = save("weg $round", round * 10L)
                sync(force = true)
                data.sessions.delete(localId(doomed))
                val kept = save("blijft $round", round * 10L + 1)
                data.favorites.set("fav-$round", false, now)
                data.profile.save(testProfile.copy(ftpW = 250 + round))
                server.account().publish(workout("w$round"))

                server.fail(op, fault)
                try {
                    assertIs<SyncResult.Failed>(engine().sync(force = true), "$op $fault")
                } catch (e: CancellationException) {
                    assertIs<Fault.Death>(fault)
                }
                now += SyncEngine.MAX_BACKOFF_MS
                sync()

                assertNull(server.account().sessions[doomed], "$op $fault")
                assertNotNull(server.account().sessions[kept], "$op $fault")
                assertEquals(round, server.account().sessions.size, "no duplicates: $op $fault")
                assertEquals(250 + round, server.account().profile?.ftpW, "$op $fault")
                assertTrue("fav-$round" !in server.account().favorites, "$op $fault")
                assertNotNull(data.workouts.get("w$round"), "$op $fault")
                assertEquals(0, db.sync().pendingCount("acc-1"), "$op $fault")
                assertEquals(SyncAccountEntity.LINKED, db.sync().account()?.status, "$op $fault")
            }
        }
    }

    @Test fun failuresBackOffAndASyncNowButtonOrAClockSetBackGetsThrough() = runTest {
        link()
        server.fail(Op.CHANGES, Fault.Answer(null), Fault.Answer(null), Fault.Answer(429, "rate_limited", 7200))
        assertEquals(SyncResult.Failed(now + 30_000, "network"), engine().sync())
        assertEquals(SyncResult.Waiting(now + 30_000), engine().sync())
        now += 30_000
        assertEquals(SyncResult.Failed(now + 60_000, "network"), engine().sync())
        assertEquals(SyncResult.Failed(now + 7_200_000, "rate_limited"), engine().sync(force = true))
        now -= 30L * 24 * 3_600_000 // the clock jumps back a month
        sync()
        assertEquals(0, db.sync().account()?.failures)
        assertEquals(30_000, SyncEngine.backoff(1))
        assertEquals(SyncEngine.MAX_BACKOFF_MS, SyncEngine.backoff(100))
    }

    @Test fun aRefusedSessionDoesNotBlockTheOthersAndIsTriedAgainByANewerApp() = runTest {
        val a = save("a", 1)
        val b = save("b", 2)
        link()
        server.fail(Op.PUT_SESSION, Fault.Answer(413, "payload_too_large"))
        assertEquals(1, sync().rejected)
        assertEquals(1, server.account().sessions.size)
        assertEquals(0, sync().sent)
        appVersion = "1.1"
        assertEquals(1, sync().sent)
        assertEquals(setOf(a, b), server.account().sessions.keys)
    }

    @Test fun aSessionDeletedOnTheSiteStaysOnThePhoneAndIsNotSentAgain() = runTest {
        val uuid = save()
        link()
        server.account().deleted += uuid
        sync()
        assertEquals(SyncState.GONE, db.sync().item("acc-1", SyncKind.SESSION, uuid)?.state)
        sync()
        assertEquals(1, server.log.count { it == Op.PUT_SESSION })
        assertNotNull(db.sessions().byUuid(uuid))
    }

    @Test fun deletingASessionThatWasNeverSentSendsNothing() = runTest {
        link()
        data.sessions.delete(localId(save()))
        sync()
        assertTrue(Op.DELETE_SESSION !in server.log && Op.PUT_SESSION !in server.log)
        assertTrue(db.sync().allItems().none { it.kind == SyncKind.SESSION })
    }

    @Test fun aSessionDeletedWhileItIsBeingUploadedIsDeletedOnTheServerNextTime() = runTest {
        val uuid = save()
        link()
        server.during = { if (it == Op.PUT_SESSION) data.sessions.delete(localId(uuid)) }
        sync()
        server.during = {}
        assertEquals(SyncState.PENDING_DELETE, db.sync().item("acc-1", SyncKind.SESSION, uuid)?.state)
        assertEquals(1, sync().deleted)
        assertTrue(server.account().sessions.isEmpty())
    }

    @Test fun aRevokedTokenOrDeletedAccountUnlinksAndKeepsEverything() = runTest {
        data.favorites.set("duur-45", true, now)
        save()
        link()
        server.tokens.clear()
        assertEquals(SyncResult.Revoked, engine().sync())
        assertNull(tokens.token)
        assertEquals(SyncAccountEntity.REVOKED, db.sync().account()?.status)
        assertEquals(1, data.sessions.all().size)
        assertEquals(setOf("duur-45"), data.favorites.ids())
        assertEquals(SyncResult.Revoked, engine().sync())
        link()
        assertEquals(2, sync().sent)
    }

    @Test fun aLostTokenMeansLinkingAgain() = runTest {
        link()
        tokens.token = null
        assertEquals(SyncResult.Revoked, engine().sync())
    }

    @Test fun anUnsupportedContractStopsUntilTheAppIsUpdated() = runTest {
        link()
        server.fail(Op.CHANGES, Fault.Answer(426, "upgrade_required"))
        assertEquals(SyncResult.UpgradeRequired, engine().sync())
        assertEquals(SyncResult.UpgradeRequired, engine().sync(force = true))
        assertEquals(1, server.log.count { it == Op.CHANGES })
        appVersion = "1.1"
        sync()
    }

    @Test fun anInvalidCursorPullsFromTheStart() = runTest {
        server.account().publish(workout("w1"))
        link()
        sync()
        server.fail(Op.CHANGES, Fault.Answer(400, "invalid_cursor"))
        assertEquals(1, sync().received)
    }

    @Test fun unlinkingKeepsEverythingAndLinkingTheSameAccountAgainContinues() = runTest {
        data.favorites.set("duur-45", true, now)
        val sent = save("weg", 1)
        save("blijft", 2)
        server.account().publish(workout("w1"))
        link()
        sync()
        engine().unlink()
        assertNull(tokens.token)
        assertTrue(server.tokens.isEmpty())
        assertEquals(SyncResult.NotLinked, engine().sync())
        assertEquals(2, data.sessions.all().size)
        assertEquals(1, data.workouts.all().size)

        data.sessions.delete(localId(sent))
        data.favorites.set("duur-45", false, now)
        link()
        val result = sync()
        assertEquals(1, result.deleted)
        assertEquals(1, server.account().sessions.size)
        assertTrue(server.account().favorites.isEmpty() && data.favorites.ids().isEmpty())
        assertEquals(2, server.log.count { it == Op.PUT_SESSION }, "what the account has is not sent again")
    }

    @Test fun unlinkingWithoutAConnectionStillForgetsTheToken() = runTest {
        link()
        server.fail(Op.UNLINK, Fault.Answer(null))
        engine().unlink()
        assertNull(tokens.token)
        assertEquals(SyncAccountEntity.NOT_LINKED, db.sync().account()?.status)
    }

    @Test fun anotherAccountGetsAllSessionsAndFavourites() = runTest {
        data.favorites.set("duur-45", true, now)
        val uuid = save()
        link("acc-1")
        sync()
        link("acc-2")
        sync()
        assertEquals(setOf(uuid), server.account("acc-2").sessions.keys)
        assertEquals(setOf("duur-45"), server.account("acc-2").favorites)
        assertEquals(listOf("acc-2"), server.tokens.values.map { it.first }, "the link with the first account is ended")
    }

    @Test fun withoutConsentNoHeartRateLeavesThePhone() = runTest {
        data.profile.save(testProfile)
        link()
        sync()
        assertEquals(55, server.account().profile?.restingHeartRate)
        server.account().consent = false
        val uuid = save()
        sync()
        val upload = server.account().sessions.getValue(uuid)
        assertNull(upload.avgHeartRate)
        assertNull(upload.heartRateSource)
        assertNull(upload.series?.heartRate)
        assertTrue(upload.blocks.all { it.avgHeartRate == null })
        assertEquals(listOf("", "190-205 W"), upload.blocks.map { it.targetText })
        // checked at the source too, not only dropped by the server
        val built = sessionUpload(testRecord(), testRecord().samples, heartRateConsent = false)
        assertTrue(built.avgHeartRate == null && built.series?.heartRate == null)
        val profile = assertNotNull(server.account().profile)
        assertNull(profile.maxHeartRate)
        assertNull(profile.restingHeartRate)
        assertNull(profile.heartRateZoneLowerBounds)
    }

    @Test fun removalsFromTheSiteAreAppliedButNotToWorkoutsAddedWithoutAnAccount() = runTest {
        data.workouts.addShared(CustomWorkoutEntity("s1", "SHARED", "Van Jos", null, "Jos", 1, 1, "{}", null, "k7Xp2", now))
        server.account().publish(workout("w1"))
        link()
        sync()
        server.account().publish(workout("w1", version = 2))
        sync()
        assertEquals(2, data.workouts.get("w1")?.version)
        server.account().publish(RemoteChange.WorkoutDeleted("w1"))
        server.account().publish(RemoteChange.WorkoutDeleted("s1"))
        sync()
        assertEquals(listOf("s1"), data.workouts.all().map { it.id })
    }

    @Test fun aFavouriteChangedOnThePhoneWinsFromTheServerUntilItIsSent() = runTest {
        link()
        data.favorites.set("duur-45", true, now)
        sync()
        server.account().publish(RemoteChange.Favorite("duur-45", true))
        data.favorites.set("duur-45", false, now)
        sync()
        assertTrue(data.favorites.ids().isEmpty())
        assertTrue(server.account().favorites.isEmpty())
        server.account().publish(RemoteChange.Favorite("duur-45", true))
        sync()
        assertEquals(setOf("duur-45"), data.favorites.ids())
    }

    @Test fun everyWorkoutIdTheAppCanProduceIsAcceptedByTheContract() {
        val ids = WorkoutLibrary.all.map { it.id } + FtpTest.RAMP_ID + FtpTest.TWENTY_MIN_ID + Uuid.generateV7().toString() + Uuid.random().toString()
        assertTrue(WorkoutLibrary.all.size > 18)
        assertEquals(emptyList(), ids.filterNot(::isWorkoutId))
    }

    @Test fun anIdTheServerWouldRefuseIsNotSentAndDoesNotBlockTheOthers() = runTest {
        link()
        data.favorites.set("Mijn workout", true, now)
        data.favorites.set("a".repeat(81), true, now)
        data.favorites.set("duur-45", true, now)
        assertEquals(0, sync().rejected)
        assertEquals(setOf("duur-45"), server.account().favorites)
        assertEquals(3, data.favorites.ids().size, "they stay favourites on the phone")
        assertEquals(0, db.sync().pendingCount("acc-1"))
    }

    @Test fun onlyOneSyncRunsAtATime() = runTest {
        link()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        server.during = { started.complete(Unit); gate.await() }
        val engine = engine()
        val first = async { engine.sync() }
        started.await()
        assertEquals(SyncResult.AlreadyRunning, engine.sync())
        gate.complete(Unit)
        assertIs<SyncResult.Done>(first.await())
    }

    /**
     * A check of the token (made whenever the screens refresh, also right after linking) holds the engine for a moment. A sync asked for in that
     * moment must run after it: answering "already running" loses it, since nothing is running that would do the work.
     */
    @Test fun aSyncAskedForDuringATokenCheckStillRuns() = runTest {
        link()
        val gate = CompletableDeferred<Unit>()
        val reading = CompletableDeferred<Unit>()
        val slow = object : TokenStore by tokens {
            var first = true
            override suspend fun read(): String? {
                if (first) { first = false; reading.complete(Unit); gate.await() }
                return tokens.read()
            }
        }
        val engine = SyncEngine(db, data.sessions, server, slow, DeviceInfo("Pixel 8", "android", appVersion), clock = { now })
        val check = async { engine.checkToken() }
        reading.await()
        val sync = async(start = CoroutineStart.UNDISPATCHED) { engine.sync() }
        gate.complete(Unit)
        check.await()
        assertIs<SyncResult.Done>(sync.await())
    }

    /** The same while linking again: what was asked for meanwhile runs with the new link. */
    @Test fun aSyncAskedForWhileLinkingStillRuns() = runTest {
        link()
        val gate = CompletableDeferred<Unit>()
        val linking = CompletableDeferred<Unit>()
        server.during = { if (it == Op.LINK) { linking.complete(Unit); gate.await() } }
        val engine = engine()
        val link = async { engine.link(server.newCode()) }
        linking.await()
        val sync = async(start = CoroutineStart.UNDISPATCHED) { engine.sync() }
        gate.complete(Unit)
        link.await()
        assertIs<SyncResult.Done>(sync.await())
    }

    @Test fun wipingDuringASyncLeavesNothingBehind() = runTest {
        server.account().publish(workout("w1"))
        link()
        server.during = { if (it == Op.CHANGES) data.wipeAll() }
        assertEquals(SyncResult.NotLinked, engine().sync())
        assertTrue(data.workouts.all().isEmpty())
        assertNull(db.sync().account())
        assertNull(tokens.token)
    }
}
