package nl.ergobuddy.ui.game.command

import nl.ergobuddy.ui.components.LocalLanguage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import nl.ergobuddy.core.command.CommandBaseline
import nl.ergobuddy.core.command.CommandBands
import nl.ergobuddy.core.command.CommandEngine
import nl.ergobuddy.core.command.CommandMood
import nl.ergobuddy.core.command.CommandOrder
import nl.ergobuddy.core.command.CommandOutcome
import nl.ergobuddy.core.command.CommandRun
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.voice.commandOrderText
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.command.CommandMeterUi
import nl.ergobuddy.ui.command.CommandPlayerUi
import nl.ergobuddy.ui.command.CommandScene
import nl.ergobuddy.ui.command.CommandSceneUi
import nl.ergobuddy.ui.command.CommandSergeant
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.ResultInfo
import nl.ergobuddy.ui.game.frame.SceneInput
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the group adds to the scene: who is in the game and the line under the water. Solo has none. */
class CommandCrowd(val players: () -> List<CommandPlayerUi>)

/** Commando for the frame. A rower alone gets a series from the clock; a group brings its own seed (the same on every phone). */
val CommandBuild: GameBuild = commandBuild(seed = null, crowd = null)

fun commandBuild(seed: Long?, crowd: CommandCrowd?): GameBuild = GameBuild(
    create = { start -> CommandRun(seed ?: start.seed ?: kotlin.random.Random.nextLong(), start.ftp.watts) },
    intro = { CommandIntro() },
    scene = { CommandGameScene(it, crowd) },
    resultExtra = { CommandResultExtra(it) },
)

@Composable
private fun CommandIntro() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(stringResource(Res.string.cmd_how_1), 14)
        Txt(stringResource(Res.string.cmd_how_2), 14)
    }
}

@Composable
private fun CommandResultExtra(info: ResultInfo) {
    val d = info.outcome.detail
    val reached = (d["reached"] as? JsonPrimitive)?.intOrNull ?: 0
    val fell = (d["fell"] as? JsonPrimitive)?.intOrNull ?: 0
    val good = info.outcome.score
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CommandSergeant(if (fell == 0) CommandMood.DONE else if ((d["fooled"] as? JsonPrimitive)?.content == "true") CommandMood.FOOLED else CommandMood.MISSED, Modifier.size(75.dp, 80.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt(if (good == 1) stringResource(Res.string.cmd_held_one) else stringResource(Res.string.cmd_held, good.toString()), 14)
            if (fell > 0) Muted(stringResource(Res.string.cmd_fell_at, fell.toString()), size = 13) else if (reached > 0) Muted("", size = 1)
        }
    }
}

/** The texts of the scene, fetched once while composing; a text with numbers has them put in with [fill] (the resources can only be formatted in composition). */
private class Texts(
    val heading: String, val strokes: String, val rate: String, val power: String, val unitRate: String, val unitPower: String, val measureWords: String, val measureNote: String,
    val done: String, val heard: String, val fooled: String, val out: String, val fooledSub: String, val missedSub: String, val fooledSubAlive: String, val missedWords: String, val livesLeft: String, val livesLast: String, val footerGroup: String, val held: String, val heldOne: String,
) {
    fun fill(template: String, vararg values: String): String {
        var out = template
        for ((i, v) in values.withIndex()) out = out.replace("\u0001$i\u0001", v)
        return out
    }
}

@Composable
private fun rememberTexts(): Texts = Texts(
    stringResource(Res.string.cmd_heading), stringResource(Res.string.cmd_strokes), stringResource(Res.string.cmd_rate), stringResource(Res.string.cmd_power),
    stringResource(Res.string.cmd_unit_rate), stringResource(Res.string.cmd_unit_power), stringResource(Res.string.cmd_measure_words), stringResource(Res.string.cmd_measure_note),
    stringResource(Res.string.cmd_done), stringResource(Res.string.cmd_heard), stringResource(Res.string.cmd_fooled), stringResource(Res.string.cmd_out),
    stringResource(Res.string.cmd_fooled_sub), stringResource(Res.string.cmd_missed_sub), stringResource(Res.string.cmd_fooled_sub_alive), stringResource(Res.string.cmd_missed_words),
    stringResource(Res.string.cmd_lives_left, "\u00010\u0001"), stringResource(Res.string.cmd_lives_last), stringResource(Res.string.cmd_footer_group, "\u00010\u0001", "\u00011\u0001"),
    stringResource(Res.string.cmd_held, "\u00010\u0001"), stringResource(Res.string.cmd_held_one),
)

/** The numbers of the screen, rounded the way the screen shows them. Used to see when the picture has to be made again. */
private data class Key(val lives: Int, val mood: CommandMood, val call: Int, val sinceMs: Long, val used: Int, val rate: Int?, val power: Int?, val outs: Int, val total: Int)

@Composable
private fun CommandGameScene(input: SceneInput, crowd: CommandCrowd?) {
    val run = input.run as CommandRun
    val texts = rememberTexts()
    val language = LocalLanguage.current
    var ui by remember { mutableStateOf(buildUi(run, crowd?.players?.invoke().orEmpty(), crowd, texts, language)) }
    LaunchedEffect(run) {
        var last: Key? = null
        while (true) {
            withFrameNanos { }
            val players = crowd?.players?.invoke().orEmpty()
            val key = keyOf(run, players)
            if (key != last) {
                last = key
                ui = buildUi(run, players, crowd, texts, language)
            }
        }
    }
    CommandScene(ui, { input.elapsedMs() }, input.insets, Modifier.fillMaxSize(), reducedMotion = input.reduced)
}

private fun keyOf(run: CommandRun, players: List<CommandPlayerUi>): Key {
    val s = run.engine.state()
    val moodKey = moodOf(run)
    return Key(run.lives, moodKey, run.call?.index ?: run.reaction?.call?.index ?: 0, since(run, moodKey), s.strokesUsed, s.rate?.roundToInt(), s.powerW?.let { run.powerW?.roundToInt() }, players.count { it.out }, players.size)
}

private fun moodOf(run: CommandRun): CommandMood {
    val r = run.reaction
    return when {
        run.call != null -> CommandMood.ORDER
        r != null -> when (r.outcome) {
            CommandOutcome.FOLLOWED -> CommandMood.DONE
            CommandOutcome.IGNORED -> CommandMood.HEARD
            CommandOutcome.FOOLED -> CommandMood.FOOLED
            CommandOutcome.MISSED -> CommandMood.MISSED
        }
        else -> CommandMood.MEASURING
    }
}

private fun since(run: CommandRun, mood: CommandMood): Long = when (mood) {
    CommandMood.ORDER -> run.issuedAtMs
    CommandMood.MEASURING -> 0L
    else -> run.reactionAtMs
}

private fun buildUi(run: CommandRun, players: List<CommandPlayerUi>, crowd: CommandCrowd?, t: Texts, language: Language): CommandSceneUi {
    val mood = moodOf(run)
    val state = run.engine.state()
    val call = run.call ?: run.reaction?.call
    val base: CommandBaseline? = run.reaction?.takeIf { run.call == null }?.baseline ?: state.baseline
    val ftp = run.ftpW
    val rate = state.rate
    val powerW = run.powerW
    val judged = mood != CommandMood.ORDER && mood != CommandMood.MEASURING
    val (rateFrom, rateTo, powerFrom, powerTo) = if (judged && call != null && base != null) zones(call.order, base, ftp) else Zones.NONE
    val heading = t.heading + " " + (call?.index ?: (run.good + 1))
    val words: String
    var sub = ""
    when (mood) {
        CommandMood.MEASURING -> words = t.measureWords
        CommandMood.ORDER -> words = commandOrderText(language, CommandRun.word(call!!.order), call.withCommand).orEmpty()
        CommandMood.DONE -> words = t.done
        CommandMood.HEARD -> words = t.heard
        CommandMood.FOOLED -> { words = t.fooled; sub = if (run.over) t.fooledSub else t.fooledSubAlive + " " + livesLine(run, t) }
        CommandMood.MISSED -> if (run.over) { words = t.out; sub = t.missedSub } else { words = t.missedWords; sub = t.missedSub + " " + livesLine(run, t) }
    }
    val left = players.count { !it.out }
    val footer = when {
        crowd != null && players.isNotEmpty() -> t.fill(t.footerGroup, left.toString(), players.size.toString())
        run.madeIt -> t.fill(t.held, CommandEngine.MAX_ORDERS.toString())
        run.over && run.good == 1 -> t.heldOne
        run.over -> t.fill(t.held, run.good.toString())
        else -> ""
    }
    val unitRate = t.unitRate
    val unitPower = t.unitPower
    return CommandSceneUi(
        mood = mood, sinceMs = since(run, mood), heading = heading, words = words,
        rate = CommandMeterUi(t.rate, rate, base?.rate, rate?.let { "${it.roundToInt()} $unitRate" } ?: "–", rateFrom, rateTo),
        power = CommandMeterUi(t.power, powerW, base?.powerW?.let { it * ftp / 100.0 }, powerW?.let { "${it.roundToInt()} $unitPower" } ?: "–", powerFrom, powerTo),
        strokesLabel = t.strokes, note = if (mood == CommandMood.MEASURING) t.measureNote else "", sub = sub,
        strokesAllowed = if (mood == CommandMood.ORDER) state.strokesAllowed else 0, strokesUsed = state.strokesUsed, players = players, footer = footer, lives = run.lives, livesTotal = CommandEngine.LIVES,
    )
}

/** "Nog 2 levens." or "Laatste leven!" after a mistake that did not end the game. */
private fun livesLine(run: CommandRun, t: Texts): String = if (run.lives <= 1) t.livesLast else t.fill(t.livesLeft, run.lives.toString())

/** The part of the bar that is the criterion of [order] against [base], in strokes per minute and watts (null: open to that end). */
private data class Zones(val rateFrom: Double?, val rateTo: Double?, val powerFrom: Double?, val powerTo: Double?) {
    companion object { val NONE = Zones(null, null, null, null) }
}

private fun zones(order: CommandOrder, base: CommandBaseline, ftp: Int): Zones {
    val b = CommandBands(base)
    fun w(share: Double) = base.powerW * share * ftp / 100.0
    return when (order) {
        CommandOrder.FASTER -> Zones(base.rate + b.doRate, null, null, null)
        CommandOrder.SLOWER -> Zones(null, base.rate - b.doRate, null, null)
        CommandOrder.STRONGER -> Zones(null, null, w(1 + b.doPower), null)
        CommandOrder.SOFTER -> Zones(null, null, null, w(1 - b.doPower))
        CommandOrder.FASTER_AND_STRONGER -> Zones(base.rate + b.doRate, null, w(1 + b.doPower), null)
        CommandOrder.FULL_POWER -> Zones(null, null, w(1 + b.doFull), null)
        CommandOrder.HOLD -> Zones(base.rate - b.holdRate, base.rate + b.holdRate, w(1 - b.holdPower), w(1 + b.holdPower))
        CommandOrder.STOP -> Zones.NONE
    }
}
