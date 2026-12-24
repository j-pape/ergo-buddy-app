package nl.ergobuddy.storage

/** The parts of the export that export format 2 added. */
internal class ExportExtras(
    val favorites: List<FavoriteEntity>,
    val workouts: List<CustomWorkoutEntity>,
    val fitness: List<FitnessMeasurementEntity>,
    val plans: List<StoredPlan>,
    val testAdvice: TestAdviceEntity?,
    val account: SyncAccountEntity?,
    val syncItems: List<SyncItemEntity>,
) {
    /** The top-level members, ending without a comma. [sessionUuids] maps local session ids to their uuid. */
    fun json(sessionUuids: Map<Long, String>): String = listOf(
        "favorites" to list(favorites) { obj("workoutId" to str(it.workoutId), "createdAt" to "${it.createdAt}") },
        "workouts" to list(workouts) {
            obj(
                "id" to str(it.id), "origin" to str(it.origin), "name" to str(it.name), "category" to opt(it.category), "sharedBy" to opt(it.sharedBy),
                "version" to "${it.version}", "schemaVersion" to "${it.schemaVersion}", "document" to str(it.document), "accountId" to opt(it.accountId),
                "shareCode" to opt(it.shareCode), "updatedAt" to "${it.updatedAt}",
            )
        },
        "fitness" to list(fitness) {
            obj(
                "session" to opt(sessionUuids[it.sessionId]), "timeMs" to "${it.timeMs}", "machine" to str(it.machine),
                "heartRateSource" to str(it.heartRateSource), "avgPowerW" to "${it.avgPowerW}", "avgHr" to "${it.avgHeartRate}",
                "avgSpm" to num(it.avgSpm), "ftpW" to "${it.ftpW}", "blockIndex" to "${it.blockIndex}",
            )
        },
        "plans" to list(plans) { plan(it) },
        "testAdvice" to (testAdvice?.let {
            obj("comparisonSinceMs" to num(it.comparisonSinceMs), "quietUntilMs" to num(it.quietUntilMs), "testPlanned" to "${it.testPlanned}")
        } ?: "null"),
        "sync" to obj(
            "account" to (account?.let {
                obj(
                    "installationId" to str(it.installationId), "status" to str(it.status), "accountId" to opt(it.accountId),
                    "accountName" to opt(it.accountName), "linkedAt" to num(it.linkedAt), "lastSyncAt" to num(it.lastSyncAt),
                )
            } ?: "null"),
            "items" to list(syncItems) {
                obj("accountId" to str(it.accountId), "kind" to str(it.kind), "entityId" to str(it.entityId), "state" to str(it.state))
            },
        ),
    ).joinToString(",\n  ", "  ") { (k, v) -> "\"$k\": $v" }

    private fun plan(s: StoredPlan): String {
        val p = s.plan
        return obj(listOf(
            "status" to str(p.status), "createdAt" to "${p.createdAt}", "goal" to str(p.goal), "weeks" to num(p.weeks), "perWeek" to "${p.perWeek}",
            "maxMinutes" to "${p.maxMinutes}", "level" to str(p.level), "startEpochDay" to "${p.startEpochDay}", "fixedDays" to p.fixedDays,
            "raceEpochDay" to num(p.raceEpochDay), "raceDistanceM" to num(p.raceDistanceM), "ftpAtStartW" to num(p.ftpAtStartW),
            "pausedSince" to num(p.pausedSince), "missedAnsweredThrough" to num(p.missedAnsweredThrough), "revision" to "${p.revision}",
            "turnOnMinutes" to num(p.turnOnMinutes), "turnOffMinutes" to num(p.turnOffMinutes), "longDay" to num(p.longDay),
            "longDayMinutes" to num(p.longDayMinutes), "raceStartMinute" to num(p.raceStartMinute),
        ) + (if (p.doneElsewhere == null) emptyList() else listOf("doneElsewhere" to str(p.doneElsewhere))) + (if (p.source != PlanEntity.UPLOADED) emptyList() else listOf(
            "source" to str(p.source), "title" to (p.title?.let { str(it) } ?: "null"),
            "ownWorkouts" to list(s.ownWorkouts) { obj("workoutId" to str(it.workoutId), "document" to str(it.document)) },
        )) + listOf(
            "planWeeks" to list(s.weeks) { w ->
                obj(
                    listOf(
                        "number" to "${w.number}", "mondays" to w.mondays, "kind" to str(w.kind), "skipped" to "${w.skipped}",
                    ) + (if (w.note == null) emptyList() else listOf("note" to str(w.note))) + listOf("workouts" to list(s.workouts.filter { it.weekNumber == w.number }) {
                        obj(
                            listOf(
                                "position" to "${it.position}", "key" to str(it.workoutKey), "workoutId" to str(it.workoutId),
                                "weekday" to num(it.weekday), "importance" to str(it.importance), "stimulus" to str(it.stimulus), "load" to "${it.load}",
                            ) + (if (it.note == null) emptyList() else listOf("note" to str(it.note))),
                        )
                    })
                )
            },
        ))
    }

    private fun obj(members: List<Pair<String, String>>) = obj(*members.toTypedArray())

    private fun obj(vararg members: Pair<String, String>) = members.joinToString(", ", "{", "}") { (k, v) -> "\"$k\": $v" }

    private fun <T> list(items: List<T>, f: (T) -> String) = items.joinToString(",", "[", "]") { f(it) }

    private fun str(v: String) = ExportJson.str(v)

    private fun opt(v: String?) = v?.let(::str) ?: "null"

    private fun num(v: Number?) = v?.toString() ?: "null"

    companion object {
        suspend fun load(db: ErgoDatabase) = ExportExtras(
            db.favorites().all(), db.workouts().all(), db.fitness().all(), PlanRepository(db.plans()).all(), db.testAdvice().get(),
            db.sync().account(), db.sync().allItems(),
        )
    }
}
