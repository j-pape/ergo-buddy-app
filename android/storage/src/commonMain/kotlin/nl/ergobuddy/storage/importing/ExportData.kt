package nl.ergobuddy.storage.importing

import kotlinx.serialization.json.Json
import nl.ergobuddy.core.profile.HrZoneMethod
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.GameRecord
import nl.ergobuddy.core.session.RecordingSource
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.storage.CustomWorkoutEntity
import nl.ergobuddy.storage.DeviceEntity
import nl.ergobuddy.storage.FavoriteEntity
import nl.ergobuddy.storage.FitnessMeasurementEntity
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.storage.PlanOwnWorkoutEntity
import nl.ergobuddy.storage.PlanWeekEntity
import nl.ergobuddy.storage.PlannedWorkoutEntity
import nl.ergobuddy.storage.StoredPlan
import nl.ergobuddy.storage.consistent
import nl.ergobuddy.storage.SyncItemEntity
import nl.ergobuddy.storage.SyncKind
import nl.ergobuddy.storage.SyncState
import nl.ergobuddy.storage.TestAdviceEntity
import nl.ergobuddy.storage.encodeIntList
import kotlin.uuid.Uuid

/** [sourceId] is the local id it had on the exporting phone; sessions are stored in that order. */
internal data class ImportedSession(val uuid: String, val record: SessionRecord, val sourceId: Long)

/** A measurement with the uuid of its session ([measurement] has no session id yet). */
internal data class ImportedMeasurement(val sessionUuid: String, val measurement: FitnessMeasurementEntity)

/** Everything in an export file, fully checked. */
internal class ExportData(
    val format: Int,
    val profile: UserProfile?,
    val devices: List<DeviceEntity>,
    val sessions: List<ImportedSession>,
    val favorites: List<FavoriteEntity> = emptyList(),
    val workouts: List<CustomWorkoutEntity> = emptyList(),
    val fitness: List<ImportedMeasurement> = emptyList(),
    val plans: List<StoredPlan> = emptyList(),
    val testAdvice: TestAdviceEntity? = null,
    val syncItems: List<SyncItemEntity> = emptyList(),
)

internal object ExportParser {
    private const val MAX_VALUE = 65_534
    private const val TEXT = 1_000
    private const val DOCUMENT = 200_000

    /** @throws InvalidExport */
    fun parse(json: String): ExportData {
        val element = try {
            Json.parseToJsonElement(json)
        } catch (e: Exception) {
            throw InvalidExport("file: not valid JSON (damaged or incomplete)")
        }
        val root = Obj(element, "file")
        root.oneOf("app", "ergo-buddy")
        val format = root.int("format")
        if (format !in 1..5) throw InvalidExport("file.format: $format is not supported by this version of the app")
        root.str("appVersion")
        root.long("exportedAt")
        val profile = if (root.isNull("profile")) null else root.obj("profile").let { p -> profile(p, format).also { p.done() } }
        val devices = root.objects("devices") { DeviceEntity(it.str("address"), it.str("name"), it.str("kind"), it.long("lastSeen")) }
        val sessions = root.objects("sessions") { session(it, format) }
        unique(sessions.map { it.uuid }.takeIf { format >= 2 }.orEmpty(), "file.sessions: the same session twice")
        if (format == 1) return ExportData(format, profile, devices, sessions).also { root.done() }

        val favorites = root.objects("favorites") { FavoriteEntity(it.str("workoutId"), it.long("createdAt")) }
        val workouts = root.objects("workouts") { w ->
            CustomWorkoutEntity(
                w.str("id"), w.oneOf("origin", CustomWorkoutEntity.OWN, CustomWorkoutEntity.SHARED), w.str("name"), w.strOrNull("category"),
                w.strOrNull("sharedBy"), w.int("version"), w.int("schemaVersion"), w.str("document", DOCUMENT), w.strOrNull("accountId"),
                w.strOrNull("shareCode"), w.long("updatedAt"),
            )
        }
        val sessionIds = sessions.map { it.uuid }.toSet()
        val fitness = root.objects("fitness") { m ->
            val uuid = m.str("session")
            if (uuid !in sessionIds) m.fail("session", "not in this file")
            ImportedMeasurement(
                uuid,
                FitnessMeasurementEntity(
                    0, m.long("timeMs"), m.str("machine"), m.str("heartRateSource"), m.double("avgPowerW"), m.double("avgHr"),
                    m.doubleOrNull("avgSpm"), m.int("ftpW"), m.int("blockIndex"),
                ),
            )
        }
        val plans = root.objects("plans", ::plan)
        val testAdvice = if (root.isNull("testAdvice")) {
            null
        } else {
            root.obj("testAdvice").let { a ->
                TestAdviceEntity(TestAdviceEntity.ID, a.longOrNull("comparisonSinceMs"), a.longOrNull("quietUntilMs"), a.bool("testPlanned"))
                    .also { a.done() }
            }
        }

        // of the sync state only the items matter; the account is linked again after an import
        val sync = root.obj("sync")
        if (!sync.isNull("account")) {
            sync.obj("account").let { a ->
                a.str("installationId")
                a.str("status")
                a.strOrNull("accountId")
                a.strOrNull("accountName")
                a.longOrNull("linkedAt")
                a.longOrNull("lastSyncAt")
                a.done()
            }
        }
        val items = sync.objects("items") {
            SyncItemEntity(
                it.str("accountId"), it.oneOf("kind", SyncKind.SESSION, SyncKind.FAVORITE, SyncKind.PROFILE), it.str("entityId"),
                it.oneOf("state", SyncState.PENDING_UPSERT, SyncState.PENDING_DELETE, SyncState.SENT, SyncState.GONE, SyncState.REJECTED, SyncState.DECLINED),
                mayBeOnServer = true,
            )
        }
        sync.done()
        root.done()
        return ExportData(format, profile, devices, sessions, favorites, workouts, fitness, plans, testAdvice, items)
    }

    private fun unique(ids: List<String>, message: String) {
        if (ids.toSet().size != ids.size) throw InvalidExport(message)
    }

    private fun profile(p: Obj, format: Int): UserProfile {
        fun bounds(name: String, size: Int): List<Int>? {
            if (p.isNull(name)) return null
            val values = p.numbers(name).filterNotNull()
            if (values.size != size || values.zipWithNext().any { (a, b) -> a >= b }) p.fail(name, "needs $size increasing numbers")
            return values
        }
        return UserProfile(
            name = p.str("name", TEXT), birthYear = p.int("birthYear", 1850..2200),
            sex = if (p.isNull("sex")) null else p.enum("sex", Sex.entries), weightKg = p.double("weightKg").also { if (it <= 0) p.fail("weightKg", "out of range") },
            heightCm = if (format >= 3) p.intOrNull("heightCm") else p.int("heightCm"), maxHr = p.intOrNull("maxHr"), restHr = p.intOrNull("restHr"), ftpW = p.intOrNull("ftpW"),
            ftpTestedAt = p.longOrNull("ftpTestedAt"), hrZoneMethod = p.enum("hrZoneMethod", HrZoneMethod.entries),
            powerZoneBoundsPct = bounds("powerZoneBoundsPct", 5), hrZoneBounds = bounds("hrZoneBounds", 4), createdAt = p.long("createdAt"),
            // format 1 did not say; a profile is only saved by finishing the onboarding or after it
            onboardingDone = if (format == 1) true else p.bool("onboardingDone"),
        )
    }

    private fun session(s: Obj, format: Int): ImportedSession {
        val sourceId = s.long("id")
        val workoutId = s.strOrNull("workoutId")
        val name = s.str("workoutName", TEXT)
        val startedAt = s.long("startedAt")
        val durationS = s.int("durationS")
        val blocks = s.objects("blocks") { b ->
            BlockRecord(
                b.int("index"), b.str("name", TEXT), b.enum("kind", BlockKind.entries), b.str("target", TEXT), b.int("durationS"),
                b.intOrNull("inTargetPct", 0..100), b.intOrNull("avgPowerW"), b.intOrNull("avgHr"),
            )
        }
        val series = s.obj("samples")
        val t = series.numbers("t")
        fun column(name: String) = series.numbers(name, 0..MAX_VALUE).also { if (it.size != t.size) series.fail(name, "length differs from t") }
        val power = column("powerW")
        val hr = column("hr")
        val spm = column("spm")
        val split = column("splitS")
        series.done()
        val samples = List(t.size) { i -> SamplePoint(t[i] ?: series.fail("t", "is null"), power[i], hr[i], spm[i], split[i]) }

        var source: RecordingSource? = null
        val uuid = if (format == 1) {
            derivedUuid(startedAt, durationS, name, workoutId)
        } else {
            val demo = s.boolOrNull("demo")
            val kind = s.strOrNull("machineKind")
            val machine = s.strOrNull("machineId")
            val heartRate = s.strOrNull("heartRateSource")
            if (demo != null || kind != null || machine != null || heartRate != null) source = RecordingSource(demo, kind, machine, heartRate)
            s.str("uuid").also { if (runCatching { Uuid.parse(it).toString() }.getOrNull() != it) s.fail("uuid", "not a UUID") }
        }
        val record = SessionRecord(
            workoutId = workoutId, workoutName = name, startedAtMs = startedAt, durationSec = durationS, distanceM = s.intOrNull("distanceM"),
            avgPowerW = s.intOrNull("avgPowerW"), avgHeartRate = s.intOrNull("avgHr"), avgSplitSec = s.intOrNull("avgSplitS"),
            avgSpm = s.intOrNull("avgSpm"), timeInTargetPct = s.intOrNull("timeInTargetPct", 0..100), ftpUsedW = s.intOrNull("ftpUsedW"),
            ftpEstimated = s.bool("ftpEstimated"), completed = s.bool("completed"), ftpCandidateW = s.intOrNull("ftpCandidateW"),
            blocks = blocks.sortedBy { it.index }, samples = samples, source = source,
            // a game of any type is kept as it is, also one this version does not know
            game = if (format >= 5 && s.has("game")) GameRecord.parse(s.rawObject("game", GameRecord.MAX_CHARS)) ?: s.fail("game", "not a game record") else null,
        )
        return ImportedSession(uuid, record, sourceId)
    }

    private const val MINUTES_PER_DAY = 24 * 60

    private fun Obj.optionalInt(name: String, range: IntRange): Int? = if (has(name)) intOrNull(name, range) else null

    private fun plan(p: Obj): StoredPlan {
        val entity = PlanEntity(
            status = p.str("status"), createdAt = p.long("createdAt"), goal = p.str("goal"), weeks = p.intOrNull("weeks"), perWeek = p.int("perWeek"),
            maxMinutes = p.int("maxMinutes"), level = p.str("level"), startEpochDay = p.long("startEpochDay"),
            fixedDays = encodeIntList(p.numbers("fixedDays", 1..7).filterNotNull())!!, raceEpochDay = p.longOrNull("raceEpochDay"),
            raceDistanceM = p.intOrNull("raceDistanceM"), ftpAtStartW = p.intOrNull("ftpAtStartW"), pausedSince = p.longOrNull("pausedSince"),
            missedAnsweredThrough = p.longOrNull("missedAnsweredThrough", Long.MIN_VALUE..Long.MAX_VALUE), revision = p.int("revision"),
            // exports made before these existed do not have them
            turnOnMinutes = p.optionalInt("turnOnMinutes", 1..MINUTES_PER_DAY), turnOffMinutes = p.optionalInt("turnOffMinutes", 1..MINUTES_PER_DAY),
            longDay = p.optionalInt("longDay", 1..7), longDayMinutes = p.optionalInt("longDayMinutes", 1..MINUTES_PER_DAY),
            raceStartMinute = p.optionalInt("raceStartMinute", 0 until MINUTES_PER_DAY),
            source = if (p.has("source")) p.str("source").also { if (it != PlanEntity.UPLOADED) p.fail("source", "only an uploaded schedule has a source") } else PlanEntity.GENERATED,
            title = if (p.has("title")) p.strOrNull("title") else null,
            doneElsewhere = if (p.has("doneElsewhere")) p.strOrNull("doneElsewhere", 20_000) else null,
        )
        val own = if (p.has("ownWorkouts")) p.objects("ownWorkouts") { PlanOwnWorkoutEntity(0, it.str("workoutId"), it.str("document", 200_000)) } else emptyList()
        if ((entity.raceEpochDay == null) != (entity.raceDistanceM == null)) p.fail("raceDistanceM", "a race has both a date and a distance")
        val workouts = mutableListOf<PlannedWorkoutEntity>()
        val weeks = p.objects("planWeeks") { w ->
            val number = w.int("number")
            workouts += w.objects("workouts") {
                PlannedWorkoutEntity(
                    0, number, it.int("position"), it.str("key"), it.str("workoutId"), it.intOrNull("weekday", 1..7), it.str("importance"),
                    it.str("stimulus"), it.int("load"), if (it.has("note")) it.strOrNull("note") else null,
                )
            }
            PlanWeekEntity(0, number, encodeIntList(w.numbers("mondays").filterNotNull())!!, w.str("kind"), w.bool("skipped"), if (w.has("note")) w.strOrNull("note", 400) else null)
        }
        if (weeks.map { it.number }.toSet().size != weeks.size || workouts.map { it.weekNumber to it.position }.toSet().size != workouts.size) {
            p.fail("planWeeks", "the same week or position twice")
        }
        return StoredPlan(entity.consistent(), weeks, workouts, own)
    }

    /**
     * Sessions of a format 1 export have no id. This one only depends on what identifies the session, so importing the same file again (or another
     * export with the same session) gives the same id.
     */
    fun derivedUuid(startedAtMs: Long, durationS: Int, name: String, workoutId: String?): String {
        val key = "$startedAtMs|$durationS|$workoutId|$name"
        fun fnv(seed: String): String {
            var hash = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis
            for (byte in (seed + key).encodeToByteArray()) hash = (hash xor (byte.toLong() and 0xFF)) * 0x100000001b3L
            return hash.toULong().toString(16).padStart(16, '0')
        }
        val time = startedAtMs.toString(16).padStart(12, '0').takeLast(12)
        val a = fnv("a")
        val b = fnv("b")
        val variant = "89ab"[b.first().digitToInt(16) and 3]
        return "${time.take(8)}-${time.drop(8)}-7${a.take(3)}-$variant${b.substring(1, 4)}-${a.takeLast(6)}${b.takeLast(6)}"
    }
}
