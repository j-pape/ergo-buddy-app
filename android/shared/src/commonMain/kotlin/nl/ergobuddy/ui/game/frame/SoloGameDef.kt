package nl.ergobuddy.ui.game.frame

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.wholeNumberText
import nl.ergobuddy.language.AppLanguage
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import nl.ergobuddy.core.game.Effort
import nl.ergobuddy.core.game.FtpBasis
import nl.ergobuddy.core.game.GameHistory
import nl.ergobuddy.core.game.GameOutcome
import nl.ergobuddy.core.game.GameRun
import nl.ergobuddy.core.game.GameSpec
import nl.ergobuddy.ui.game.GamePicture
import org.jetbrains.compose.resources.StringResource

/** What a game is made from when it starts: the FTP its effort is measured against and what the rower did before. */
class GameStart(val ftp: FtpBasis, val history: GameHistory, val option: String? = null, val seed: Long? = null)

/** One choice on the start page of a game that has them (the route of Schatduiken): [id] is stored with the game as `option`, the texts are shown on its card. */
class GameOption(val id: String, val title: StringResource, val subtitle: StringResource)

/**
 * What a scene is given to draw one frame. Everything that changes per frame is a function to call in the draw block (reading them anywhere else makes the whole
 * screen recompose). [s] is the size of one design unit in dp (the screens are drawn on 822 x 369 units); the scene covers the screen from its left edge to
 * 590 units of the design, full bleed: keep texts inside [insets].
 */
class SceneInput(
    val run: GameRun,
    /** The clock of the rowing machine now; null before the first sample. */
    val now: () -> Long?,
    /** The start of the game on that clock; null while it is not known. */
    val startMs: () -> Long?,
    val effort: () -> Effort,
    val ui: FrameUi,
    val s: Float,
    val insets: PaddingValues,
    /** Animations are off (the system asks for it): draw the end state of what moves. */
    val reduced: Boolean,
) {
    /** Milliseconds since the start of the game; 0 before it. */
    fun elapsedMs(): Long {
        val n = now() ?: return 0L
        val st = startMs() ?: return 0L
        return (n - st).coerceAtLeast(0L)
    }
}

/** What the result of a game shows of its own, next to the score and the comparison. */
class ResultInfo(val outcome: GameOutcome, val result: FrameResult)

/** The parts a game brings to the frame; a game that has none yet is not offered. */
class GameBuild(
    /** A fresh engine for one run. */
    val create: (GameStart) -> GameRun,
    /** The rules on the start page (the left card). */
    val intro: @Composable () -> Unit,
    /** The scene: everything left of the three tiles, drawn full bleed. */
    val scene: @Composable (SceneInput) -> Unit,
    /** What the right card of the start page shows under the own best (for instance the mountains of Bergop); gets the own best, null when there is none. */
    val side: (@Composable (GameOutcome?) -> Unit)? = null,
    /** What the result shows beside the score (for instance the tops that were climbed); nothing by default. */
    val resultExtra: @Composable (ResultInfo) -> Unit = {},
    /** The choices of the start page, the first one is selected; the best and the previous game are kept per choice. Empty for a game without them. */
    val options: List<GameOption> = emptyList(),
    /** What the third tile shows instead of the split (for a game that counts something else); gets the scene's input. */
    val tile: (@Composable (SceneInput) -> Unit)? = null,
)

/**
 * A game of the shared frame, registered on the Games side: its card, its way of storing and showing the score, and (when it is built) its parts.
 * A new game needs a [GameSpec], a picture, texts, and a [GameBuild]; the frame does the rest.
 */
class SoloGameDef(
    val spec: GameSpec,
    val picture: GamePicture,
    /** The tint of the card. */
    val tint: Color,
    val title: StringResource,
    val cardText: StringResource,
    /** The choice a group is made with, as the group pages know it ("climb"). */
    val groupChoice: String,
    /** How long a game takes, for the pairing screen. */
    val minutes: Int,
    /** The score as a number with its unit ("3.940 m"); [scoreText] puts the words of the language around it. */
    val formatScore: (Int) -> String,
    /** The weight of a new stroke in the smoothed effort (the share of the old value is the rest). */
    val smoothing: Double = 0.4,
    val build: GameBuild? = null,
    /** The words around the score (`%1$s punten`); null when the number says it. */
    val scoreWords: StringResource? = null,
) {
    val id: String get() = spec.id
}

/** All the games of the frame, in the order of the Games side. */
object SoloGames {
    val all: List<SoloGameDef> get() = listOf(ClimbGame, DiveGame, TugGame, CommandGame)

    /** The ones that can be played. */
    val playable: List<SoloGameDef> get() = all.filter { it.build != null }

    /** Also the Afvalrace, which has no card: it is reached from Race. */
    fun byId(id: String): SoloGameDef? = (all + KnockoutGame).firstOrNull { it.id == id }
}

/** "3.940" in Dutch, "3,940" in English: whole numbers with their thousands separated. */
fun thousands(n: Int, language: Language = AppLanguage.current): String = wholeNumberText(n, language)

/** The score as it is shown. */
@Composable
fun SoloGameDef.scoreText(score: Int): String = scoreWords?.let { stringResource(it, formatScore(score)) } ?: formatScore(score)
