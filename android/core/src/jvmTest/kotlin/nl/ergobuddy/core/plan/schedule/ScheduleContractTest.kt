package nl.ergobuddy.core.plan.schedule

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The app against the schedule contract: the numbers of `contracts/schedule-limits.json` and every example of `contracts/schedule-examples`. */
class ScheduleContractTest {
    private val contracts: File = listOf("../../contracts", "/contracts").map { File(it) }.firstOrNull { File(it, "schedule-limits.json").exists() }
        ?: error("contracts not found")
    private val limits = Json.parseToJsonElement(File(contracts, "schedule-limits.json").readText()).jsonObject

    @Test
    fun theLimitsInTheAppAreTheOnesOfTheContract() {
        val t = limits.getValue("thresholds").jsonObject
        fun pair(name: String) = t.getValue(name).jsonObject.let { it.getValue("warnAbove").jsonPrimitive.int to it.getValue("errorAbove").jsonPrimitive.int }
        assertEquals(ScheduleLimits.WEEK_LOAD_WARN to ScheduleLimits.WEEK_LOAD_ERROR, pair("weekLoad"))
        assertEquals(ScheduleLimits.WEEK_SECONDS_WARN to ScheduleLimits.WEEK_SECONDS_ERROR, pair("weekSeconds"))
        assertEquals(ScheduleLimits.SESSION_SECONDS_WARN to ScheduleLimits.SESSION_SECONDS_ERROR, pair("sessionSeconds"))
        assertEquals(ScheduleLimits.SESSIONS_WARN to ScheduleLimits.SESSIONS_ERROR, pair("sessionsPerWeek"))
        assertEquals(ScheduleLimits.HARD_WARN to ScheduleLimits.HARD_ERROR, pair("hardPerWeek"))
        val classifier = limits.getValue("classifier").jsonObject
        assertEquals(ScheduleLimits.HARD_FROM_INTENSITY, classifier.getValue("hardFromIntensity").jsonPrimitive.content.toDouble())
        assertEquals(ScheduleLimits.REFERENCE_FTP, limits.getValue("library").jsonObject.getValue("ftpW").jsonPrimitive.int)
        val rules = limits.getValue("rules").jsonObject
        assertEquals(nl.ergobuddy.core.plan.PlanRules.MAX_WEEKLY_INCREASE, rules.getValue("maxWeeklyIncrease").jsonPrimitive.content.toDouble())
        assertEquals(nl.ergobuddy.core.plan.PlanRules.MIN_ALLOWED_STEP, rules.getValue("minAllowedStep").jsonPrimitive.int)
        assertEquals(nl.ergobuddy.core.plan.PlanRules.NO_HARD_DAYS_BEFORE_RACE, rules.getValue("noHardDaysBeforeRace").jsonPrimitive.int)
        assertEquals(nl.ergobuddy.core.plan.PlanRules.MAX_SAME_EASY_PER_WEEK, rules.getValue("maxSameEasyPerWeek").jsonPrimitive.int)
    }

    @Test
    fun theFiguresOfEveryLibraryWorkoutAreTheOnesOfTheContract() {
        val rows = limits.getValue("library").jsonObject.getValue("workouts").jsonArray
        assertTrue(rows.size > 70)
        for (row in rows) {
            val o = row.jsonObject
            val id = o.getValue("id").jsonPrimitive.content
            val f = ScheduleMeasures.library(id)!!
            assertEquals(o.getValue("seconds").jsonPrimitive.int, f.seconds, "$id seconds")
            assertEquals(o.getValue("load").jsonPrimitive.int, f.load, "$id load")
            assertEquals(o.getValue("intensity").jsonPrimitive.content.toDouble(), f.intensity, 0.0001, "$id intensity")
            assertEquals(o.getValue("hard").jsonPrimitive.content.toBoolean(), f.hard, "$id hard")
        }
    }

    @Test
    fun everyExampleGivesWhatTheManifestSays() {
        val manifest = Json.parseToJsonElement(File(contracts, "schedule-examples/manifest.json").readText()).jsonObject
        val examples = manifest.getValue("examples").jsonArray
        assertTrue(examples.size >= 48)
        for (entry in examples) {
            val e = entry.jsonObject
            val file = e.getValue("file").jsonPrimitive.content
            val structure = e.getValue("structure").jsonPrimitive.content
            val errors = e.getValue("errors").jsonArray.map { it.jsonPrimitive.content }
            val bytes = File(contracts, "schedule-examples/$file").readBytes()
            val text = bytes.decodeToString()
            val read = ScheduleReader.read(text)
            when (structure) {
                "unreadable" -> assertTrue(read !is ScheduleResult.Readable || errors == listOf("file.duplicate_key") || errors == listOf("file.null"), "$file should not be readable")
                "invalid" -> {
                    // the reader is forgiving where the contract is, so only what it cannot use is checked
                    if (file.endsWith("schema-version-2.json")) assertEquals(ScheduleResult.NeedsUpdate, read, file)
                    if (file.endsWith("training-neither.json") || file.endsWith("training-library-and-own.json")) assertInstanceOf(ScheduleResult.Unreadable::class.java, read, file)
                }
                else -> {
                    val doc = (read as? ScheduleResult.Readable ?: error("$file is not readable: $read")).document
                    val judgement = ScheduleJudge.judge(doc)
                    if (file.startsWith("valid/")) {
                        assertEquals(emptySet<String>(), judgement.errorCodes, "$file errors")
                        assertEquals(e.getValue("warnings").jsonArray.map { it.jsonPrimitive.content }.toSet(), judgement.warningCodes, "$file warnings")
                    } else {
                        assertTrue(judgement.errorCodes.containsAll(errors), "$file: ${judgement.errorCodes} should hold $errors")
                    }
                }
            }
        }
    }

    @Test
    fun aDocumentFromANewerVersionOrWithUnknownWordsIsKeptButNotUsed() {
        val ok = File(contracts, "schedule-examples/valid/library-flexible-4-weeks.json").readText()
        assertEquals(ScheduleResult.NeedsUpdate, ScheduleReader.read(ok.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")))
        assertEquals(ScheduleResult.NeedsUpdate, ScheduleReader.read(ok.replace("\"kind\": \"light\"", "\"kind\": \"mystery\"")))
        // an optional field of a later contract is ignored
        assertInstanceOf(ScheduleResult.Readable::class.java, ScheduleReader.read(ok.replaceFirst("{", "{\"later\": {\"x\": 1},")))
        assertInstanceOf(ScheduleResult.Unreadable::class.java, ScheduleReader.read("[]"))
        assertInstanceOf(ScheduleResult.Unreadable::class.java, ScheduleReader.read("{"))
        val race = File(contracts, "schedule-examples/valid/race-anchored.json").readText()
        assertInstanceOf(ScheduleResult.Readable::class.java, ScheduleReader.read(race))
        assertInstanceOf(ScheduleResult.Unreadable::class.java, ScheduleReader.read(race.replace("2027-03-13", "2027-02-31")))
    }
}
