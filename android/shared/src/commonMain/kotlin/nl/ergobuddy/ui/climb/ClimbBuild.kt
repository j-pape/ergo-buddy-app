package nl.ergobuddy.ui.climb

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import nl.ergobuddy.core.climb.ClimbDetail
import nl.ergobuddy.core.climb.ClimbModel
import nl.ergobuddy.core.climb.ClimbRun
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.LocalLanguage
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.GameMark
import nl.ergobuddy.ui.game.GameMarkIcon
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.ResultInfo
import nl.ergobuddy.ui.game.frame.thousands
import org.jetbrains.compose.resources.stringResource

/** What Bergop brings to the frame: its engine, the rules on the start page, the scene and what the result adds. */
object ClimbBuild {
    val build = GameBuild(
        create = { ClimbRun() },
        intro = { Intro() },
        side = { best -> Mountains(best) },
        scene = { input -> ClimbScene(input) },
        resultExtra = { info -> Result(info) },
    )
}

@Composable
private fun Intro() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt(stringResource(Res.string.climb_rules), 15)
        Muted(stringResource(Res.string.climb_effort_note), size = 13)
    }
}

/** "DE BERGEN OP JE WEG": the eleven tops in two columns, as drawn, with a tick for each one the own best has climbed. */
@Composable
private fun Mountains(best: nl.ergobuddy.core.game.GameOutcome?) {
    val tops = ClimbModel.shownTops(LocalLanguage.current)
    val climbed = (best?.detail?.get(ClimbDetail.TOPS) as? JsonPrimitive)?.intOrNull ?: 0
    if (best != null) Muted(
        if (climbed > 0) stringResource(Res.string.climb_last_top, tops[climbed - 1].name, climbed.toString()) else stringResource(Res.string.climb_no_top_yet), size = 13,
    )
    Muted(stringResource(Res.string.climb_mountains), size = 12)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (column in 0..1) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (i in ClimbModel.TOPS.indices) {
                if (i % 2 != column) continue
                val t = tops[i]
                val done = i < climbed
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (done) androidx.compose.foundation.layout.Box(Modifier.width(20.dp)) { GameMarkIcon(GameMark.CHECK, 12.dp, Color(0xFF0E7C45)) } else Txt((i + 1).toString(), 11, Modifier.width(20.dp), FontWeight.Bold, Color(0xFF5F5A7E), maxLines = 1)
                    Txt(t.name, 12, Modifier.weight(1f), FontWeight.Bold, maxLines = 1)
                    Txt(thousands(t.metres), 11, color = Color(0xFF5F5A7E))
                }
            }
        }
    }
}

@Composable
private fun Result(info: ResultInfo) {
    val d = info.outcome.detail
    val names = ClimbModel.shownTops(LocalLanguage.current)
    val tops = (d[ClimbDetail.TOPS] as? JsonPrimitive)?.intOrNull ?: 0
    val avg = (d[ClimbDetail.AVG_EFFORT] as? JsonPrimitive)?.intOrNull ?: 0
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (info.outcome.complete && tops > 0) Txt(stringResource(Res.string.climb_result_joke), 15, weight = FontWeight.Bold)
        if (info.outcome.complete) Muted(stringResource(Res.string.climb_result_rolled, thousands(info.outcome.score)), size = 13)
        Muted(
            if (tops > 0) stringResource(Res.string.climb_result_last_top, names[tops - 1].name, avg.toString()) else stringResource(Res.string.climb_result_no_top, avg.toString()),
            size = 13,
        )
        Muted(stringResource(Res.string.climb_result_list, tops.toString()), Modifier.padding(top = 4.dp), size = 11)
        for ((i, t) in names.withIndex()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (i < tops) GameMarkIcon(GameMark.CHECK, 10.dp, Color(0xFF0E7C45)) else androidx.compose.foundation.layout.Spacer(Modifier.padding(5.dp))
                Txt(t.name, 12, Modifier.weight(1f), if (i < tops) FontWeight.Bold else FontWeight.Normal, if (i < tops) Color(0xFF1F1B3A) else Color(0xFF9A96B4))
                Txt(thousands(t.metres), 12, color = Color(0xFF9A96B4))
            }
        }
    }
}
