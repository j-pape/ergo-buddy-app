package nl.ergobuddy.share

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.ui.share.ShareImageData
import nl.ergobuddy.ui.share.shareBaseName
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The website draws the same share images. Both check themselves against
 * contracts/share-images.json, so the values on the pictures do not drift apart.
 */
class ShareImagesFixtureTest {
    private val fixture: JsonObject = run {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "contracts/share-images.json").isFile) dir = dir.parentFile
        // In the build container the contracts are mounted at /contracts.
        val file = dir?.let { File(it, "contracts/share-images.json") } ?: File("/contracts/share-images.json")
        Json.parseToJsonElement(file.readText()).jsonObject
    }

    private fun JsonElement.text() = jsonPrimitive.content
    private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.int

    @Test fun theValuesAreThoseOfTheSharedExample() {
        val training = fixture.getValue("training").jsonObject
        val summary = training.getValue("summary").jsonObject
        val expected = fixture.getValue("expected").jsonObject
        val blocks = training.getValue("blocks").jsonArray.mapIndexed { i, b ->
            val block = b.jsonObject
            BlockRecord(i, block.getValue("name").text(), BlockKind.INTERVAL, block.getValue("targetText").text(), block.number("durationS"), null, null, null)
        }
        val startedAt = 1_797_933_600_000L // 2026-12-22T10:00:00Z, as in the fixture
        val record = SessionRecord(
            null, training.getValue("name").text(), startedAt, training.number("durationS"), summary.number("distanceM"), summary.number("avgPowerW"),
            summary.number("avgHeartRate"), null, summary.number("avgSpm"), summary.number("timeInTargetPct"), null, false, true, null, blocks, emptyList(),
        )

        val data = ShareImageData.from(record, expected.getValue("date").text())

        val values = expected.getValue("values").jsonObject
        assertEquals(
            listOf("durationSec", "distanceM", "avgPowerW", "splitSec", "strokeRate", "inTargetPct", "avgHeartRate").map { values.number(it) },
            listOf(data.durationSec, data.distanceM, data.avgPowerW, data.splitSec, data.strokeRate, data.inTargetPct, data.avgHeartRate),
        )
        assertEquals(expected.getValue("title").text(), data.title)
        assertEquals(
            (expected.getValue("bandsW") as JsonArray).map { band -> band.jsonArray.map { it.jsonPrimitive.int }.let { it[0]..it[1] } },
            data.blocks.map { it.bandW },
        )
        assertEquals(expected.getValue("fileBase").text(), shareBaseName(startedAt, 60))
    }
}
