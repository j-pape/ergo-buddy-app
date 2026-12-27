package nl.ergobuddy.core.voice

/** The eight orders of Commando as the coach says them (the game's own enum maps onto this one). */
enum class CommandWord { FASTER, SLOWER, STRONGER, SOFTER, FASTER_AND_STRONGER, FULL_POWER, STOP, HOLD }

/** What the coach says in Commando. [Order] is said exactly as it is shown; "Stop" and "Houd vast" only exist with commando. */
sealed interface CommandCue {
    data class Order(val word: CommandWord, val withCommand: Boolean) : CommandCue

    /** "We meten je normale tempo. Roei rustig door." */
    data object Measuring : CommandCue

    /** "Goed zo!": a commando order done. */
    data object Followed : CommandCue

    /** "Goed gehoord!": an order without commando rightly left alone. */
    data object Ignored : CommandCue

    /** "Gefopt!": an order without commando done; the rower is out. */
    data object Fooled : CommandCue

    /** "Je bent af!" */
    data object Out : CommandCue

    /** "Je hield het [orders] bevelen vol." */
    data class Held(val orders: Int) : CommandCue
}

/** What the coach says in Touwtrekken. The forms for a team and for a rower alone differ in the words only. */
enum class TugCue { PULL, TEAM_AHEAD, TEAM_BEHIND, TEN_SECONDS, ROUND_WON, ROUND_LOST, TEAM_WON, TEAM_LOST, SOLO_AHEAD, SOLO_BEHIND, SOLO_WON }

/** What the coach says in Schatduiken. */
enum class DiveCue { DIVE, TREASURE, ROCK, HALFWAY, THIRTY_SECONDS, DONE }

/** The eleven tops of Bergop, from low to high. */
enum class ClimbPeak { VAALSERBERG, SNOWDON, BEN_NEVIS, MONT_VENTOUX, OLYMPUS, TEIDE, MATTERHORN, MONT_BLANC, KILIMANJARO, DENALI, EVEREST }

/** What the coach says in Bergop. */
sealed interface ClimbCue {
    data object Push : ClimbCue
    data object RollBack : ClimbCue
    data class Top(val peak: ClimbPeak) : ClimbCue
    data object OneMinute : ClimbCue
    data object Done : ClimbCue
}

/** What the coach says in the Afvalrace. */
enum class KnockoutCue { BOTTOM, STAY, OUT, FINAL, WON }
