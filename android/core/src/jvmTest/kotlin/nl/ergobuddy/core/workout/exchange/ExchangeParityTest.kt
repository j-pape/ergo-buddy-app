package nl.ergobuddy.core.workout.exchange

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The app and the website must expand and calculate the same: `contracts/fixtures/analysis.json` holds the website's figures for the contract's
 * examples and its library (`contracts/library/library.json`), made with the athlete of an anonymous visitor.
 */
class ExchangeParityTest {
    private val ftp = 140

    private fun find(path: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val file = File(dir, path)
            if (file.exists()) return file
            dir = dir.parentFile
        }
        error("$path not found")
    }

    private fun documents(): List<String> =
        find("contracts/examples").listFiles { f -> f.extension == "json" }!!.sortedBy { it.name }.map { it.readText() } +
            (Json.parseToJsonElement(find("contracts/library/library.json").readText()) as JsonArray).map { it.toString() }

    private fun parsed(document: String) = assertIs<ExchangeResult.Readable>(ExchangeParser.parse(document), document.take(120)).workout

    @Test fun everyFigureOfTheWebsiteIsTheSameHere() {
        val expected = Json.parseToJsonElement(find("contracts/fixtures/analysis.json").readText()) as JsonArray
        val documents = documents()
        assertEquals(expected.size, documents.size, "the fixture covers the examples and the library")
        for ((entry, document) in expected.zip(documents)) {
            val o = entry as JsonObject
            fun int(name: String) = (o.getValue(name) as JsonPrimitive).content.toInt()
            val id = o.getValue("id").takeIf { it !== JsonNull }?.let { (it as JsonPrimitive).content }
            assertEquals(
                ExchangeFigures(int("durationSeconds"), int("distanceMeters"), int("averageIntensity"), int("load"), int("blockCount")),
                parsed(document).figures(ftp),
                "figures of $id",
            )
        }
    }

    /** The website's library is a copy of the app's: expanding it must give the app's own blocks, names like "Tabata 1.3" included. */
    @Test fun theWebsitesLibraryExpandsToTheAppsBlocks() {
        val context = ResolveContext(EffectiveFtp(200, false), HeartRateZones())
        val library = Json.parseToJsonElement(find("contracts/library/library.json").readText()) as JsonArray
        var compared = 0
        for (document in library) {
            val id = ((document as JsonObject).getValue("id") as JsonPrimitive).content
            val app = WorkoutLibrary.byId(id) ?: continue
            val exchange = parsed(document.toString())
            val expected = app.resolve(context).blocks
            val actual = exchange.templates(200).map { it.resolve(context) }
            assertEquals(expected.map { it.name }, actual.map { it.name }, id)
            assertEquals(expected.map { it.kind }, actual.map { it.kind }, id)
            assertEquals(expected.map { it.target }, actual.map { it.target }, id)
            assertEquals(expected.map { it.spmRange }, actual.map { it.spmRange }, id)
            assertEquals(expected.map { it.distanceM ?: it.durationSec }, actual.map { it.distanceM ?: it.durationSec }, id)
            compared++
        }
        assertEquals(library.size, compared, "every workout of the website's library is in the app")
    }
}
