package nl.ergobuddy.core.energy

import nl.ergobuddy.core.language.decimalText
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SamplePoint
import nl.ergobuddy.core.session.SampleHold
import nl.ergobuddy.core.session.SessionRecord

/**
 * The energy a rower generated, in watt hours (Wh). Only what was really delivered counts: power x time, also in a rest that is rowed lightly (distance
 * and average power include it as well); standing still adds nothing. The calories of the machine are never used (they include the body's own use).
 *
 * The same function serves new and old sessions, so every phone gets the same number from the same series. Wh stays unrounded ([Double]); the watt
 * seconds are summed as whole numbers, so the result does not depend on the order of additions.
 */
object Energy {
    /** Raise when the rule above changes: sessions stored with a lower version are computed again. */
    const val VERSION = 1

    /** From the 1 Hz series: power x seconds, each point held until the next one ([SampleHold]); a point without power adds nothing. Null when no point has power. */
    fun fromSamples(samples: List<SamplePoint>): Double? {
        if (samples.none { it.powerW != null }) return null
        var wattSeconds = 0L
        for ((i, p) in samples.withIndex()) wattSeconds += (p.powerW ?: 0).toLong() * SampleHold.holdSec(samples, i)
        return wattSeconds / 3600.0
    }

    /** From the block results: average power x duration per block (rest blocks too). Null when no block has an average power. */
    fun fromBlocks(blocks: List<BlockRecord>): Double? {
        if (blocks.none { it.avgPowerW != null }) return null
        return blocks.sumOf { (it.avgPowerW ?: 0).toLong() * it.durationSec.coerceAtLeast(0) } / 3600.0
    }

    /** From the session average: average power x duration. Null without an average power. */
    fun fromAverage(avgPowerW: Int?, durationSec: Int): Double? = avgPowerW?.let { it.toLong() * durationSec.coerceAtLeast(0) / 3600.0 }

    /** The series, else the blocks, else the session average; null when there is no power at all (then no energy is shown anywhere). */
    fun of(samples: List<SamplePoint>, blocks: List<BlockRecord>, avgPowerW: Int?, durationSec: Int): Double? =
        fromSamples(samples) ?: fromBlocks(blocks) ?: fromAverage(avgPowerW, durationSec)

    fun of(record: SessionRecord): Double? = of(record.samples, record.blocks, record.avgPowerW, record.durationSec)
}

/** How an amount of energy is shown: [value] and [unit] (`115` `Wh`, `6,9` `kWh`). */
data class EnergyText(val value: String, val unit: String) {
    override fun toString() = "$value $unit"
}

object EnergyFormat {
    /**
     * Below 1000 whole Wh, from there kWh with one decimal. Rounded first, so 999.6 reads `1,0 kWh` and never `1000 Wh`. Null when it rounds
     * to nothing (below half a Wh): such a session shows no energy.
     */
    fun text(wh: Double, language: Language = Language.CANONICAL): EnergyText? {
        if (wh.isNaN() || wh < 0.5) return null
        val whole = roundHalfUpInt(wh)
        if (whole < 1000) return EnergyText(whole.toString(), "Wh")
        val tenths = roundHalfUpInt(wh / 100.0)
        return EnergyText(decimalText(tenths.toLong(), language), "kWh")
    }
}
