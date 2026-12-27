package nl.ergobuddy.storage

import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.displayAvgSplitSec
import nl.ergobuddy.core.session.displaySplitSec

/** Writes the export JSON by hand (no serialization library needed for a one-way, flat structure). */
internal object ExportJson {
    suspend fun build(
        exportedAtMs: Long,
        appVersion: String,
        profile: UserProfile?,
        devices: List<DeviceEntity>,
        sessions: List<StoredSession>,
        extras: ExportExtras,
        samplesOf: suspend (Long) -> List<SamplePoint>,
    ): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"app\": \"ergo-buddy\",\n  \"format\": ${format(profile, extras, sessions)},\n  \"appVersion\": ${str(appVersion)},\n  \"exportedAt\": $exportedAtMs,\n")
        sb.append("  \"profile\": ").append(profile?.let { profileJson(it) } ?: "null").append(",\n")
        sb.append("  \"devices\": [").append(devices.joinToString(",") { "\n    {\"address\": ${str(it.address)}, \"name\": ${str(it.name)}, \"kind\": ${str(it.kind)}, \"lastSeen\": ${it.lastSeen}}" })
        sb.append(if (devices.isEmpty()) "],\n" else "\n  ],\n")
        sb.append("  \"sessions\": [")
        sessions.forEachIndexed { i, s ->
            if (i > 0) sb.append(",")
            sb.append("\n    ").append(sessionJson(s, samplesOf(s.id)))
        }
        sb.append(if (sessions.isEmpty()) "],\n" else "\n  ],\n")
        sb.append(extras.json(sessions.associate { it.id to it.uuid })).append("\n")
        sb.append("}\n")
        return sb.toString()
    }

    /**
     * 3 only when the profile has no height, which versions that know formats 1 and 2 cannot read: they then say that the file is from a newer
     * version. With a height the file stays format 2, so those versions can still import it. 4 when a schedule that somebody else made is in it:
     * an older version would take it for a plan of its own planner. 5 when a session has a game (a race) on it: an older version would refuse the
     * member. Every file without those stays in the lowest format that fits, so an export without races can still be imported by an older app.
     */
    private fun format(profile: UserProfile?, extras: ExportExtras, sessions: List<StoredSession>) = when {
        sessions.any { it.record.game != null } -> 5
        extras.plans.any { it.plan.source == PlanEntity.UPLOADED || it.plan.doneElsewhere != null } -> 4
        profile != null && profile.heightCm == null -> 3
        else -> 2
    }

    private fun profileJson(p: UserProfile) = "{" + listOf(
        "name" to str(p.name), "birthYear" to "${p.birthYear}", "sex" to opt(p.sex?.name), "weightKg" to "${p.weightKg}", "heightCm" to num(p.heightCm),
        "maxHr" to num(p.maxHr), "restHr" to num(p.restHr), "ftpW" to num(p.ftpW), "ftpTestedAt" to num(p.ftpTestedAt), "hrZoneMethod" to str(p.hrZoneMethod.name),
        "powerZoneBoundsPct" to (encodeIntList(p.powerZoneBoundsPct) ?: "null"), "hrZoneBounds" to (encodeIntList(p.hrZoneBounds) ?: "null"),
        "createdAt" to "${p.createdAt}", "onboardingDone" to "${p.onboardingDone}",
    ).joinToString(", ") { (k, v) -> "\"$k\": $v" } + "}"

    private fun sessionJson(s: StoredSession, samples: List<SamplePoint>): String {
        val r = s.record
        val fields = listOf(
            "id" to "${s.id}", "workoutId" to opt(r.workoutId), "workoutName" to str(r.workoutName), "startedAt" to "${r.startedAtMs}", "durationS" to "${r.durationSec}",
            "distanceM" to num(r.distanceM), "avgPowerW" to num(r.avgPowerW), "avgHr" to num(r.avgHeartRate), "avgSplitS" to num(r.displayAvgSplitSec), "avgSpm" to num(r.avgSpm),
            "timeInTargetPct" to num(r.timeInTargetPct), "ftpUsedW" to num(r.ftpUsedW), "ftpEstimated" to "${r.ftpEstimated}", "completed" to "${r.completed}",
            "ftpCandidateW" to num(r.ftpCandidateW),
            "uuid" to str(s.uuid), "demo" to (r.source?.demo?.toString() ?: "null"), "machineKind" to opt(r.source?.machineKind),
            "machineId" to opt(r.source?.machineId), "heartRateSource" to opt(r.source?.heartRateSource),
            "blocks" to r.blocks.joinToString(",", "[", "]") { b ->
                "{\"index\": ${b.index}, \"name\": ${str(b.name)}, \"kind\": ${str(b.kind.name)}, \"target\": ${str(b.targetText)}, \"durationS\": ${b.durationSec}, " +
                    "\"inTargetPct\": ${num(b.inTargetPct)}, \"avgPowerW\": ${num(b.avgPowerW)}, \"avgHr\": ${num(b.avgHeartRate)}}"
            },
            // columns instead of objects: a one-hour session stays around 100 KB
            "samples" to "{\"t\": ${col(samples) { it.tSec }}, \"powerW\": ${col(samples) { it.powerW }}, \"hr\": ${col(samples) { it.heartRate }}, " +
                "\"spm\": ${col(samples) { it.spm }}, \"splitS\": ${col(samples) { it.displaySplitSec }}}",
        )
        // only when there is one: the member does not exist in the formats before 5
        val all = r.game?.let { fields + ("game" to it.json) } ?: fields
        return "{" + all.joinToString(", ") { (k, v) -> "\"$k\": $v" } + "}"
    }

    private fun col(samples: List<SamplePoint>, f: (SamplePoint) -> Int?): String = samples.joinToString(",", "[", "]") { f(it)?.toString() ?: "null" }

    private fun num(v: Number?) = v?.toString() ?: "null"

    private fun opt(v: String?) = v?.let(::str) ?: "null"

    fun str(v: String): String {
        val sb = StringBuilder("\"")
        for (c in v) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }
}
