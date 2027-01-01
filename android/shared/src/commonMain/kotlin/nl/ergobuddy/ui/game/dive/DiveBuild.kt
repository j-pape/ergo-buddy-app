package nl.ergobuddy.ui.game.dive

import nl.ergobuddy.ui.components.counted
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import nl.ergobuddy.core.dive.DiveCourse
import nl.ergobuddy.core.dive.DiveRoute
import nl.ergobuddy.core.dive.DiveRun
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.GameOption
import nl.ergobuddy.ui.game.frame.ResultInfo
import org.jetbrains.compose.resources.stringResource

/**
 * The parts of Schatduiken for the shared frame. A solo game sails the route chosen on the start page (the reef is four minutes, the cave six); a group sails the route its starter chose ([diveRun] makes the run
 * for either).
 */
val DiveBuild = GameBuild(
    create = { start -> diveRun(DiveRoute.of(start.option ?: "reef") ?: DiveRoute.REEF) },
    options = listOf(
        GameOption("reef", Res.string.dive_route_reef, Res.string.dive_route_reef_sub),
        GameOption("cave", Res.string.dive_route_cave, Res.string.dive_route_cave_sub),
    ),
    intro = { DiveIntro() },
    scene = { DiveScene(it) },
    resultExtra = { DiveResultExtra(it) },
)

/** A run on [route]. */
fun diveRun(route: DiveRoute, demoPhase: Int = 0): DiveRun = DiveRun(DiveCourse.of(route), demoPhase)

@Composable
private fun DiveIntro() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(stringResource(Res.string.dive_how_1), 14)
        Txt(stringResource(Res.string.dive_how_2), 14)
        Muted(stringResource(Res.string.dive_how_3), size = 13)
    }
}

@Composable
private fun DiveResultExtra(info: ResultInfo) {
    val d = info.outcome.detail
    fun n(name: String) = (d[name] as? JsonPrimitive)?.intOrNull ?: 0
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Muted(stringResource(Res.string.dive_found_title), size = 12)
        val route = ((d["option"] as? JsonPrimitive)?.content)?.let { DiveRoute.of(it) } ?: DiveRoute.REEF
        val prizes = DiveCourse.of(route).prizes
        Txt(stringResource(Res.string.dive_found_coins, n("coins").toString(), prizes.count { !it.chest }.toString()), 14)
        Txt(stringResource(Res.string.dive_found_chests, n("chests").toString(), prizes.count { it.chest }.toString()), 14)
        Txt(counted(n("rocks"), Res.string.dive_found_rocks_one, Res.string.dive_found_rocks, n("rocks").toString()), 14)
        Muted(stringResource(if (n("middle") >= 60) Res.string.dive_middle_all else Res.string.dive_middle, n("middle").toString()), size = 13)
    }
}
