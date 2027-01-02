package nl.ergobuddy.ui.energy

import nl.ergobuddy.ui.components.midSentence
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.ui.components.LocalLanguage
import androidx.compose.runtime.Composable
import nl.ergobuddy.core.energy.AmountPrefix
import nl.ergobuddy.core.energy.EnergyComparisons
import nl.ergobuddy.core.energy.EnergyFormat
import nl.ergobuddy.core.energy.PeriodTotal
import nl.ergobuddy.core.energy.PeriodType
import nl.ergobuddy.core.energy.WordedAmount
import nl.ergobuddy.core.profile.CivilDate
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.settings.monthName
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The four wordings of a comparison: a sentence and a short form, each in the singular (a number below 2) and the plural. */
internal class ComparisonTexts(val one: StringResource, val many: StringResource, val shortOne: StringResource, val shortMany: StringResource)

/** The wordings by id; a test checks that every comparison of the table in `:core` has its own. */
internal val comparisonTexts: Map<String, ComparisonTexts> = mapOf(
    "led_uur" to ComparisonTexts(Res.string.cmp_led_uur_one, Res.string.cmp_led_uur_many, Res.string.cmp_led_uur_short_one, Res.string.cmp_led_uur_short_many),
    "telefoon" to ComparisonTexts(Res.string.cmp_telefoon_one, Res.string.cmp_telefoon_many, Res.string.cmp_telefoon_short_one, Res.string.cmp_telefoon_short_many),
    "thee" to ComparisonTexts(Res.string.cmp_thee_one, Res.string.cmp_thee_many, Res.string.cmp_thee_short_one, Res.string.cmp_thee_short_many),
    "tosti" to ComparisonTexts(Res.string.cmp_tosti_one, Res.string.cmp_tosti_many, Res.string.cmp_tosti_short_one, Res.string.cmp_tosti_short_many),
    "tv_uur" to ComparisonTexts(Res.string.cmp_tv_uur_one, Res.string.cmp_tv_uur_many, Res.string.cmp_tv_uur_short_one, Res.string.cmp_tv_uur_short_many),
    "auto_km" to ComparisonTexts(Res.string.cmp_auto_km_one, Res.string.cmp_auto_km_many, Res.string.cmp_auto_km_short_one, Res.string.cmp_auto_km_short_many),
    "douche_min" to ComparisonTexts(Res.string.cmp_douche_min_one, Res.string.cmp_douche_min_many, Res.string.cmp_douche_min_short_one, Res.string.cmp_douche_min_short_many),
    "was" to ComparisonTexts(Res.string.cmp_was_one, Res.string.cmp_was_many, Res.string.cmp_was_short_one, Res.string.cmp_was_short_many),
    "stofzuigen_min" to ComparisonTexts(Res.string.cmp_stofzuigen_min_one, Res.string.cmp_stofzuigen_min_many, Res.string.cmp_stofzuigen_min_short_one, Res.string.cmp_stofzuigen_min_short_many),
    "koelkast_dag" to ComparisonTexts(Res.string.cmp_koelkast_dag_one, Res.string.cmp_koelkast_dag_many, Res.string.cmp_koelkast_dag_short_one, Res.string.cmp_koelkast_dag_short_many),
    "vaatwasser" to ComparisonTexts(Res.string.cmp_vaatwasser_one, Res.string.cmp_vaatwasser_many, Res.string.cmp_vaatwasser_short_one, Res.string.cmp_vaatwasser_short_many),
    "huishouden_dag" to ComparisonTexts(Res.string.cmp_huishouden_dag_one, Res.string.cmp_huishouden_dag_many, Res.string.cmp_huishouden_dag_short_one, Res.string.cmp_huishouden_dag_short_many),
)

/** The amount in words: `bijna 4`, `ongeveer 4,5`, `10`. */
@Composable
internal fun amountText(w: WordedAmount): String = when (w.prefix) {
    AmountPrefix.NONE -> w.number
    AmountPrefix.ALMOST -> stringResource(Res.string.energy_almost) + " " + w.number
    AmountPrefix.MORE_THAN -> stringResource(Res.string.energy_more) + " " + w.number
    AmountPrefix.ABOUT -> stringResource(Res.string.energy_about) + " " + w.number
}

/** The sentence of comparison [id] for [wh] ("Genoeg om 4 koppen thee te zetten."); null for an unknown id. */
@Composable
fun comparisonSentence(id: String?, wh: Double): String? = comparisonText(id, wh, short = false)

/** The short form ("4 koppen thee") for the line per workout. */
@Composable
fun comparisonShort(id: String?, wh: Double): String? = comparisonText(id, wh, short = true)

@Composable
private fun comparisonText(id: String?, wh: Double, short: Boolean): String? {
    val c = EnergyComparisons.byId(id) ?: return null
    val t = comparisonTexts[c.id] ?: return null
    val w = EnergyComparisons.word(EnergyComparisons.amount(wh, c), LocalLanguage.current)
    val res = if (short) (if (w.plural) t.shortMany else t.shortOne) else (if (w.plural) t.many else t.one)
    return stringResource(res, amountText(w))
}

/** `115 Wh`, `6,9 kWh`; null when it rounds to nothing (then nothing is shown). */
fun energyText(wh: Double?, language: Language): String? = wh?.let { EnergyFormat.text(it, language)?.toString() }

/** "Dit seizoen", "Seizoen 2025/2026", "November 2026", "Week van 14 december", "Alles". */
@Composable
fun periodName(total: PeriodTotal): String {
    val start: CivilDate? = total.id.start
    return when (total.id.type) {
        PeriodType.ALL -> stringResource(Res.string.energy_name_all)
        PeriodType.WEEK -> if (total.current) stringResource(Res.string.energy_name_week)
        else stringResource(Res.string.energy_name_week_of, start!!.day.toString() + " " + monthName(start.month).midSentence())
        PeriodType.MONTH -> if (total.current) stringResource(Res.string.energy_name_month)
        else stringResource(Res.string.energy_name_month_of, monthName(start!!.month).replaceFirstChar { it.uppercase() }, start.year)
        PeriodType.SEASON -> if (total.current) stringResource(Res.string.energy_name_season)
        else stringResource(Res.string.energy_name_season_of, start!!.year, start.year + 1)
    }
}

@Composable
fun workoutsText(count: Int): String = if (count == 1) stringResource(Res.string.energy_workouts_one) else stringResource(Res.string.energy_workouts_many, count)
