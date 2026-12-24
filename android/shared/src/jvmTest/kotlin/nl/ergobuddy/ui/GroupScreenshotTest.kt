package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.group.ConnectionState
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.group.GroupPreview
import nl.ergobuddy.core.group.GroupInitials
import nl.ergobuddy.group.GroupInvitation
import nl.ergobuddy.group.GroupOver
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.GroupTrouble
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.group.GroupWorkoutRef
import nl.ergobuddy.group.Lobby
import nl.ergobuddy.group.LobbyMember
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.GroupActions
import nl.ergobuddy.ui.group.GroupChoice
import nl.ergobuddy.ui.group.GroupContext
import nl.ergobuddy.ui.group.GroupPage
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.group.memberColours
import nl.ergobuddy.ui.group.noColour
import androidx.compose.ui.graphics.luminance
import org.jetbrains.skia.EncodedImageFormat
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The group screens in portrait and landscape at phone size; PNGs go to `ergobuddy.screenshotDir/group`. */
@OptIn(ExperimentalComposeUiApi::class)
class GroupScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group").apply { mkdirs() }

    private val choices = listOf(GroupChoice("tabata-roeien", "Tabata roeien", 12, GroupWorkoutRef.Library("tabata-roeien")))

    private fun member(name: String, starter: Boolean = false, erg: Boolean = true, left: Boolean = false, away: Boolean = false) =
        LobbyMember(name, name, false, starter, erg, left, away)

    /** The people in the group as [viewer] sees them; Mark is the starter. */
    private fun crowd(viewer: String) = listOf(
        member("Mark", starter = true), member("Sanne"), member("Annemarie-Louise de", erg = false), member("Tom", left = true),
        member("Eva", away = true),
    ).mapIndexed { i, it ->
        // the last one's letters have not arrived yet
        it.copy(self = it.name == viewer, letters = listOf("MA", "SA", "AD", "TO", null)[i], colour = i.takeIf { n -> n < 4 })
    }

    /** An own workout of the starter that nobody else has, with a long name. */
    private val preview = GroupPreview(
        "Zelfgemaakte piramide met heel lange naam voor de dinsdagavondgroep", "Rustig opbouwen en dan weer terug.",
        buildList {
            for ((i, watts) in listOf(150, 180, 210, 240, 210, 180, 150).withIndex()) {
                add(Block("Blok ${i + 1}", BlockKind.INTERVAL, BlockDuration.Time(180), Target.Power(watts, watts + 20)))
                if (i < 6) add(Block("Rust", BlockKind.REST, BlockDuration.Time(60)))
            }
        },
        ftpW = 200, ftpEstimated = true,
    )

    private fun lobby(starter: Boolean, connection: ConnectionState = ConnectionState.Online) = GroupStep.InLobby(
        Lobby("ABCD2345", "Pyramide 4×4", 1920, if (starter) 1_798_106_400_000 else null, starter, crowd(if (starter) "Mark" else "Sanne"), connection),
    )

    private fun render(name: String, state: GroupUiState, linked: Boolean = true) {
        for (landscape in listOf(false, true)) {
            val (w, h) = if (landscape) 1644 to 738 else 738 to 1644
            val context = GroupContext("Sanne", linked, choices, 1_798_000_000_000) { 60 }
            val scene = ImageComposeScene(w, h, Density(2f)) {
                ErgoTheme(1f) {
                    Surface(Modifier.fillMaxSize(), color = Palette.bg) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { GroupPage(state, context, GroupActions(), landscape) }
                    }
                }
            }
            try {
                val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                File(dir, "$name${if (landscape) "" else "-staand"}.png").writeBytes(bytes)
                assertTrue(bytes.size > 5_000, "$name rendered ${bytes.size} bytes")
            } finally {
                scene.close()
            }
        }
    }

    /** The names that have a button to remove them, as a screen reader hears it. */
    private fun removable(step: GroupStep): List<String> {
        val harness = UiHarness {
            ErgoTheme(1f) { GroupPage(GroupUiState(step), GroupContext("x", true, choices, 0) { 0 }, GroupActions(), landscape = false) }
        }
        return try {
            harness.frames()
            harness.nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                .filter { it.endsWith(" verwijderen") }.map { it.removeSuffix(" verwijderen") }.distinct()
        } finally {
            harness.close()
        }
    }

    @Test
    fun onlyTheStarterCanRemoveAndNeverTheStarterOrSomebodyGone() {
        assertEquals(listOf("Sanne", "Annemarie-Louise de", "Eva"), removable(lobby(starter = true)))
        assertEquals(emptyList(), removable(lobby(starter = false)))
    }

    @Test
    fun theLettersAreReadableOnEveryColour() {
        for (colour in memberColours + noColour) {
            val contrast = (maxOf(colour.luminance(), Palette.ink.luminance()) + 0.05f) / (minOf(colour.luminance(), Palette.ink.luminance()) + 0.05f)
            assertTrue(contrast >= 4.5f, "$colour: $contrast")
        }
    }

    /** A full boat with the letters the starter's phone would give them. */
    private fun people(count: Int): List<LobbyMember> {
        val names = listOf("Mark", "Sanne", "Annemarie-Louise", "Tom", "Eva", "Jos", "Joost", "Mark Smit", "Maud", "Sanne", "Tim", "Eva")
        val taken = LinkedHashSet<String>()
        return (0 until count).map { i ->
            val name = names[i % names.size]
            val letters = GroupInitials.assign(name, i + 1, taken).also(taken::add)
            LobbyMember("m$i", name, self = i == 0, starter = i == 0, rowerConnected = i % 3 != 2, left = false, away = i % 7 == 6, letters = letters, colour = i)
        }
    }

    @Test
    fun noTwoPeopleInTheLobbyShowTheSameLetters() {
        for (count in listOf(2, 8, 12, 20)) {
            val members = people(count)
            assertEquals(count, members.map { it.letters }.toSet().size, "$count")
            val harness = UiHarness(1644, 738) {
                ErgoTheme(1f) { GroupPage(GroupUiState(GroupStep.InLobby(Lobby("ABCD2345", "x", 60, null, true, members, ConnectionState.Online, preview = preview))), GroupContext("x", true, choices, 0) { 0 }, GroupActions(), true) }
            }
            try {
                harness.frames()
                val dots = harness.nodes().flatMap(harness::texts).filter { it.length == 2 && it == it.uppercase() && it[0].isLetter() }
                assertTrue(dots.isNotEmpty(), "$count")
                assertEquals(dots.size, dots.toSet().size, "$count: $dots")
            } finally {
                harness.close()
            }
        }
    }

    /** On a phone that lies on the rowing machine the start button and the people are there without scrolling, also with larger text. */
    @Test
    fun theLandscapeLobbyFitsOnOneScreen() {
        for ((width, height) in listOf(822 to 369, 890 to 400, 851 to 393)) for (fontScale in listOf(1f, 1.3f)) for (count in listOf(2, 12, 20)) {
            for (starter in listOf(true, false)) {
                val members = people(count).mapIndexed { i, m -> m.copy(self = i == if (starter) 0 else 1) }
                val state = GroupUiState(GroupStep.InLobby(Lobby("ABCD2345", preview.name, 1920, null, starter, members, ConnectionState.Online, preview = preview)))
                val harness = UiHarness(width * 2, height * 2, fontScale) {
                    ErgoTheme(1f) { Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { GroupPage(state, GroupContext("x", true, choices, 0) { 0 }, GroupActions(), true) } }
                }
                try {
                    harness.frames()
                    val what = "$width x $height, $fontScale, $count, starter $starter"
                    val main = harness.findText(if (starter) "Start" else "Wachten tot Mark start")
                    assertTrue(main != null && main.boundsInRoot.height > 0 && main.boundsInRoot.bottom <= height * 2, "$what: ${main?.boundsInRoot}")
                    assertTrue(harness.findText("ABCD 2345") != null, what)
                    // the first of the people is on screen: by name, or in a full boat as "jij"
                    val first = if (count <= 8) (if (starter) "Mark (jij)" else "Mark") else (if (starter) "jij" else "Mark")
                    assertTrue(harness.findText(first) != null, "$what: $first")
                } finally {
                    harness.close()
                }
            }
        }
    }

    /** Somebody else reads the code off this screen: it is whole and large, on two real phones and a larger one, in both directions. */
    @Test
    fun theCodeAndTheShareButtonAreInSight() {
        val phones = listOf(822 to 369, 890 to 400, 851 to 393)
        for ((long, short) in phones) for (landscape in listOf(true, false)) for (fontScale in listOf(1f, 1.3f)) for (count in listOf(1, 2, 6, 12)) {
            for ((starter, oneBlock) in listOf(true to false, false to true)) {
                val width = if (landscape) long else short
                val height = if (landscape) short else long
                val members = people(count).mapIndexed { i, m -> m.copy(self = i == 0, starter = starter && i == 0) }
                val shown = if (oneBlock) preview.copy(blocks = preview.blocks.take(1)) else preview
                val state = GroupUiState(GroupStep.InLobby(Lobby("ABCD2345", shown.name, 1920, null, starter, members, ConnectionState.Online, preview = shown)))
                val harness = UiHarness(width * 2, height * 2, fontScale) {
                    ErgoTheme(1f) { Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { GroupPage(state, GroupContext("x", true, choices, 0) { 0 }, GroupActions(), landscape) } }
                }
                try {
                    harness.frames()
                    val what = "$width x $height, $fontScale, $count, starter $starter"
                    fun whole(text: String) {
                        val node = assertNotNull(harness.findText(text), "$what: no \"$text\"")
                        val bounds = node.boundsInRoot
                        assertTrue(bounds.height >= node.size.height - 1 && bounds.width >= node.size.width - 1 && bounds.bottom <= height * 2, "$what: \"$text\" $bounds ${node.size}")
                    }
                    whole("ABCD 2345")
                    whole("Deel de link")
                    if (starter) whole("Start")
                    val code = harness.findText("ABCD 2345")!!
                    // at least the size of the workout's name (22 sp)
                    assertTrue(code.size.height >= 22 * 2 * fontScale, "$what: ${code.size}")
                } finally {
                    harness.close()
                }
            }
        }
        render("uitnodigen-alleen", lobby(starter = true).let { GroupUiState(GroupStep.InLobby(it.lobby.copy(members = it.lobby.members.take(1), preview = preview.copy(blocks = preview.blocks.take(1))))) })
    }

    @Test
    fun aTapOnTheCodeCopiesIt() {
        val harness = UiHarness(1644, 738) {
            ErgoTheme(1f) { GroupPage(GroupUiState(lobby(starter = false)), GroupContext("x", true, choices, 0) { 0 }, GroupActions(), true) }
        }
        try {
            harness.frames()
            assertNotNull(harness.findText("Tik om te kopiëren"))
            harness.click(harness.findText("ABCD 2345")!!)
            assertNotNull(harness.findText("Code gekopieerd"))
        } finally {
            harness.close()
        }
    }

    /** What the starter is asked when they press Start, if anything. */
    private fun questionOnStart(plannedAtMs: Long?, now: Long): Pair<Boolean, String?> {
        var started = false
        val members = people(2).map { it.copy(rowerConnected = true, away = false) }
        val state = GroupUiState(GroupStep.InLobby(Lobby("ABCD2345", "x", 60, plannedAtMs, true, members, ConnectionState.Online)))
        val harness = UiHarness(1644, 738) {
            ErgoTheme(1f) { GroupPage(state, GroupContext("x", true, choices, now) { 0 }, GroupActions(onStart = { started = true }), true) }
        }
        return try {
            harness.frames()
            harness.click(harness.findText("Start")!!)
            started to harness.nodes().flatMap(harness::texts).firstOrNull { "gepland om" in it }
        } finally {
            harness.close()
        }
    }

    @Test
    fun startingWellBeforeThePlannedTimeAsksFirst() {
        val planned = 1_798_000_000_000
        assertEquals(true to null, questionOnStart(null, planned))
        assertEquals(true to null, questionOnStart(planned, planned - 5 * 60_000))
        assertEquals(true to null, questionOnStart(planned, planned + 60_000))
        val (started, question) = questionOnStart(planned, planned - 3_600_000)
        assertEquals(false, started)
        assertTrue(question != null)
    }

    @Test
    fun allScreens() {
        render("start", GroupUiState())
        render("start-guest", GroupUiState(trouble = GroupTrouble.CLOSED), linked = false)
        render(
            "invited",
            GroupUiState(GroupStep.Invited("ABCD2345", GroupInvitation("Mark", GroupWorkoutRef.Library("x"), "Pyramide 4×4", 1920, 1_798_106_400_000, 1_798_120_000_000))),
        )
        render("lobby-starter", GroupUiState(lobby(starter = true)))
        render("lobby-member-offline", GroupUiState(lobby(starter = false, ConnectionState.Reconnecting)))
        render("removed", GroupUiState(GroupStep.Over(GroupOver.REMOVED)))
        for (count in listOf(2, 12)) for (starter in listOf(true, false)) {
            val members = people(count).mapIndexed { i, m -> m.copy(self = i == if (starter) 0 else 1) }
            render(
                "wachtruimte-${if (starter) "starter" else "gast"}-$count",
                GroupUiState(GroupStep.InLobby(Lobby("ABCD2345", "Pyramide 4×4", 1920, null, starter, members, ConnectionState.Online, preview = preview))),
            )
        }
        render("uitnodiging-onbekende-workout", GroupUiState(GroupStep.Invited("ABCD2345", GroupInvitation("Mark", GroupWorkoutRef.Library("x"), preview.name, 1620, null, 0), preview)))
        val own = Lobby("ABCD2345", preview.name, 1620, null, false, people(4).mapIndexed { i, m -> m.copy(self = i == 1) }, ConnectionState.Online, preview = preview)
        render("wachtruimte-onbekende-workout", GroupUiState(GroupStep.InLobby(own)))
        val counting = Lobby("ABCD2345", "Pyramide 4×4", 1920, null, true, people(3), ConnectionState.Online, startsInSec = 3)
        render("aftellen", GroupUiState(GroupStep.InLobby(counting)))
    }
}
