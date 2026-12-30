package nl.ergobuddy.core.workout.library

import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.FtpTest8
import nl.ergobuddy.core.ramp.RampProtocol
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.library.TargetSpec.HeartRateZone
import nl.ergobuddy.core.workout.library.TargetSpec.PowerPctFtp
import nl.ergobuddy.core.workout.library.TargetSpec.PowerWatts
import nl.ergobuddy.core.workout.library.TargetSpec.SplitPctFtp
import nl.ergobuddy.core.workout.library.TargetSpec.StrokeRate

/** The context for a user: own or estimated FTP and the heart rate zones of the profile (needs the current year for the age estimate). */
fun UserProfile.resolveContext(currentYear: Int): ResolveContext = ResolveContext(effectiveFtp(), heartRateZones(currentYear))

/**
 * The built-in workouts (decision P1: in code, not editable). Power targets are percent of FTP (P2), so every workout also works with the estimated FTP.
 * Every workout starts with a warm-up and ends with a cool-down; rests between repeats have no target (P5). Names and descriptions are Dutch content.
 * Zones for reference: Z2 duur 55-75 %, Z3 tempo 75-90 %, Z4 drempel 90-105 %, Z5 VO2max 105-120 %, Z6 sprint above 120 % FTP.
 */
object WorkoutLibrary {
    // ---- building blocks
    private fun warmup(min: Int, from: Int = 50, to: Int = 65) =
        BlockTemplate("Warming-up", BlockKind.WARMUP, min * 60, PowerPctFtp(from, to), 18..20)

    private fun cooldown(min: Int) = BlockTemplate("Cooldown", BlockKind.COOLDOWN, min * 60, PowerPctFtp(45, 60), 16..20)

    private fun rest(sec: Int, name: String = "Rust") = BlockTemplate(name, BlockKind.REST, sec)

    private fun work(name: String, sec: Int, target: TargetSpec?, spm: IntRange?, kind: BlockKind = BlockKind.INTERVAL) =
        BlockTemplate(name, kind, sec, target, spm)

    /** [n] repeats of [block] with a numbered name ("Interval 1"), with [restSec] between the repeats (not after the last one). */
    private fun repeats(n: Int, label: String, sec: Int, target: TargetSpec, spm: IntRange, restSec: Int): List<BlockTemplate> =
        (1..n).flatMap { i ->
            buildList {
                add(work("$label $i", sec, target, spm))
                if (i < n) add(rest(restSec))
            }
        }

    private fun workout(
        id: String, name: String, category: WorkoutCategory, description: String, blocks: List<BlockTemplate>, openEnded: Boolean = false,
    ) = WorkoutTemplate(id, name, category, description, blocks, openEnded)

    /** A steady block of [min] minutes (used to build the varied endurance workouts). */
    private fun duur(label: String, sec: Int, pct: IntRange = 62..72, spm: IntRange = 18..20) = work(label, sec, PowerPctFtp(pct.first, pct.last), spm)

    /** Consecutive blocks with a stroke rate as target, [sec] seconds each: the power is free. */
    private fun tempoSteps(sec: Int, rates: List<Int>) = rates.map { work("Tempo", sec, StrokeRate(it), null) }

    /** Efforts of the given lengths with the rests between them. */
    private fun series(label: String, secs: List<Int>, rests: List<Int>, target: (Int) -> TargetSpec, spm: (Int) -> IntRange): List<BlockTemplate> =
        secs.flatMapIndexed { i, sec ->
            buildList {
                add(work("$label ${i + 1}", sec, target(sec), spm(sec)))
                if (i < secs.size - 1) add(rest(rests[i]))
            }
        }

    /**
     * One set of a fast interval series: efforts of [works] seconds with [rests] seconds between them. The blocks have no number and ask the coach
     * for short cues only ([BlockTemplate.shortCues]).
     */
    private fun hiitSet(works: List<Int>, rests: List<Int>, target: (Int) -> TargetSpec, spm: IntRange): List<BlockTemplate> =
        works.flatMapIndexed { i, sec ->
            buildList {
                add(work("Hard", sec, target(sec), spm).copy(shortCues = true))
                if (i < works.size - 1) add(rest(rests[i]).copy(shortCues = true))
            }
        }

    /** [sets] equal sets with a longer rest between them. */
    private fun hiitSets(sets: Int, reps: Int, onSec: Int, offSec: Int, setRestSec: Int, target: TargetSpec, spm: IntRange) =
        (1..sets).flatMap { s ->
            hiitSet(List(reps) { onSec }, List(reps - 1) { offSec }, { target }, spm) + if (s < sets) listOf(rest(setRestSec)) else emptyList()
        }

    private fun meters(name: String, m: Int, target: TargetSpec?, spm: IntRange, kind: BlockKind = BlockKind.INTERVAL, estimatePctFtp: Int? = null) =
        BlockTemplate(name, kind, 0, target, spm, distanceM = m, estimatePctFtp = estimatePctFtp)

    /** [n] repeats of [m] metres with [restSec] between them. */
    private fun distanceRepeats(n: Int, m: Int, target: TargetSpec, spm: IntRange, restSec: Int) =
        (1..n).flatMap { i ->
            buildList {
                add(meters("Interval $i", m, target, spm))
                if (i < n) add(rest(restSec))
            }
        }

    // ---- Duur
    val duurtraining3x10 = workout(
        "duurtraining-3x10", "Duurtraining 3×10", WorkoutCategory.DUUR,
        "Drie blokken van 10 minuten in hartslagzone 2 met korte rust ertussen. Rustig en gelijkmatig; praten moet kunnen.",
        listOf(warmup(8, 45, 60)) + repeats(3, "Duur", 600, HeartRateZone(2), 18..20, 120) + cooldown(5),
    )
    val rustigDuur30 = workout(
        "rustig-duur-30", "Rustig duur 30 min", WorkoutCategory.DUUR,
        "Eén rustig blok van 20 minuten in hartslagzone 2. Ideaal voor een korte, makkelijke trainingsdag.",
        listOf(
            warmup(5, 45, 60),
            work("Duur", 1200, HeartRateZone(2), 18..20),
            cooldown(5),
        ),
    )
    val duur45 = workout(
        "duur-45", "Duur 45 min", WorkoutCategory.DUUR,
        "Een aaneengesloten blok van 35 minuten op duurvermogen (zone 2 tot onderkant tempo). Bouwt je basis op.",
        listOf(
            warmup(5, 45, 60),
            work("Duur", 2100, PowerPctFtp(62, 72), 18..22),
            cooldown(5),
        ),
    )
    val langeDuur60 = workout(
        "lange-duur-60", "Lange duur 60 min", WorkoutCategory.DUUR,
        "Een uur roeien waarvan 50 minuten in hartslagzone 2. Houd het rustig en let op je techniek.",
        listOf(
            warmup(5, 45, 60),
            work("Duur", 3000, HeartRateZone(2), 18..20),
            cooldown(5),
        ),
    )

    // ---- Drempel
    val tempotraining4x6 = workout(
        "tempotraining-4x6", "Tempotraining 4×6", WorkoutCategory.DREMPEL,
        "Vier blokken van 6 minuten op tempo-split (zone 3, ongeveer 85 tot 95 % FTP), met 2 minuten rust. Je doel is een vaste split.",
        listOf(warmup(10)) + repeats(4, "Tempo", 360, SplitPctFtp(85, 95), 22..24, 120) + cooldown(5),
    )
    val drempel3x8 = workout(
        "drempel-3x8", "Drempel 3×8", WorkoutCategory.DREMPEL,
        "Drie blokken van 8 minuten op drempelvermogen (95 tot 102 % FTP) met 3 minuten rust. Zwaar maar beheersbaar.",
        listOf(warmup(10)) + repeats(3, "Drempel", 480, PowerPctFtp(95, 102), 24..26, 180) + cooldown(5),
    )
    val drempel2x15 = workout(
        "drempel-2x15", "Drempel 2×15", WorkoutCategory.DREMPEL,
        "Twee lange blokken van 15 minuten net onder je drempel (90 tot 100 % FTP) met 4 minuten rust. Leert je gelijkmatig volhouden.",
        listOf(warmup(10)) + repeats(2, "Drempel", 900, PowerPctFtp(90, 100), 22..26, 240) + cooldown(5),
    )

    // ---- Interval
    /** Same shape as the original demo: power, power, split and heart rate blocks, but now relative to the user. */
    val pyramide4x4 = workout(
        "pyramide-4x4", "Pyramide 4×4", WorkoutCategory.INTERVAL,
        "Een afwisselende training van vier blokken van 4 tot 6 minuten: twee keer drempelvermogen, daarna tempo-split en een hartslagblok.",
        listOf(
            warmup(5, 55, 70),
            work("Drempel 1", 240, PowerPctFtp(100, 110), 24..26),
            rest(120),
            work("Drempel 2", 240, PowerPctFtp(100, 110), 24..26),
            rest(120),
            work("Tempo", 240, SplitPctFtp(85, 95), 22..24),
            rest(120),
            work("Duur", 360, HeartRateZone(3), 18..20),
            cooldown(5),
        ),
    )
    val interval6x3 = workout(
        "interval-6x3", "Interval 6×3", WorkoutCategory.INTERVAL,
        "Zes keer 3 minuten op VO2max-vermogen (105 tot 115 % FTP) met 2 minuten rust. Hard, maar kort genoeg om vol te houden.",
        listOf(warmup(10)) + repeats(6, "Interval", 180, PowerPctFtp(105, 115), 26..30, 120) + cooldown(5),
    )
    val overUnders4x5 = workout(
        "over-unders-4x5", "Over-unders 4×5", WorkoutCategory.INTERVAL,
        "Vier reeksen van 5 minuten: 3 minuten net onder je drempel, dan 2 minuten erboven. Leert je met vermoeidheid door te roeien.",
        listOf(warmup(10)) + (1..4).flatMap { i ->
            buildList {
                add(work("Onder $i", 180, PowerPctFtp(90, 95), 24..26))
                add(work("Over $i", 120, PowerPctFtp(105, 110), 26..28))
                if (i < 4) add(rest(180))
            }
        } + cooldown(5),
    )
    val interval10x1 = workout(
        "interval-10x1", "Interval 10×1", WorkoutCategory.INTERVAL,
        "Tien keer 1 minuut hard (115 tot 125 % FTP) met 1 minuut rust. Kort en pittig; goed voor je topvermogen.",
        listOf(warmup(10)) + repeats(10, "Interval", 60, PowerPctFtp(115, 125), 28..32, 60) + cooldown(5),
    )

    // ---- Sprint
    val sprint8x30 = workout(
        "sprint-8x30", "Sprint 8×30 sec", WorkoutCategory.SPRINT,
        "Acht sprints van 30 seconden met 90 seconden rust. Geef alles in de sprint; neem de rust echt.",
        listOf(warmup(10)) + repeats(8, "Sprint", 30, PowerPctFtp(130, 160), 30..36, 90) + cooldown(5),
    )
    val sprint10x20 = workout(
        "sprint-10x20", "Sprint 10×20 sec", WorkoutCategory.SPRINT,
        "Tien explosieve sprints van 20 seconden met 100 seconden rust. Snel starten, hoog tempo.",
        listOf(warmup(10)) + repeats(10, "Sprint", 20, PowerPctFtp(140, 170), 32..38, 100) + cooldown(5),
    )
    val tabata = workout(
        "tabata-roeien", "Tabata-roeien", WorkoutCategory.SPRINT,
        "Twee rondes van 8 keer 20 seconden maximaal en 10 seconden rust, met 4 minuten rust tussen de rondes. Heel zwaar.",
        listOf(warmup(10)) + (1..2).flatMap { round ->
            buildList {
                for (i in 1..8) {
                    add(work("Tabata $round.$i", 20, PowerPctFtp(130, 170), 30..38))
                    if (i < 8) add(rest(10, "Rust"))
                }
                if (round < 2) add(rest(240, "Rust tussen rondes"))
            }
        } + cooldown(5),
    )

    // ---- Herstel
    val herstelroeien20 = workout(
        "herstelroeien-20", "Herstelroeien 20 min", WorkoutCategory.HERSTEL,
        "Heel rustig roeien om de benen los te maken na een zware dag. Houd het vermogen laag en het slagtempo zacht.",
        listOf(
            warmup(5, 40, 55),
            work("Herstel", 600, PowerPctFtp(50, 60), 16..20),
            cooldown(5),
        ),
    )
    val losroeien15 = workout(
        "losroeien-15", "Losroeien 15 min", WorkoutCategory.HERSTEL,
        "Een korte, makkelijke sessie van een kwartier om te bewegen zonder te belasten. Goed na een rustdag of wedstrijd.",
        listOf(
            warmup(3, 40, 55),
            work("Los", 540, PowerPctFtp(45, 60), 16..18),
            cooldown(3),
        ),
    )

    // ---- Test
    /**
     * The 20 minute test (protocol A), the second option: easy warm-up with a few short efforts and an easy cool-down **without watt targets**
     * (the rower finds the effort), 20 minutes all-out in a block without target ([BlockKind.TEST], so no "too hard" status), FTP = average power x 0.95 ([FtpTest]).
     */
    val ftpTest20 = workout(
        FtpTest.TWENTY_MIN_ID, "FTP-test 20 min", WorkoutCategory.TEST,
        "Twintig minuten zo hard mogelijk, gelijkmatig verdeeld. Je gemiddelde vermogen maal 0,95 is je FTP. Begin niet te hard.",
        buildList {
            add(BlockTemplate("Warming-up", BlockKind.WARMUP, 8 * 60, null, 18..20))
            for (i in 1..3) {
                add(work("Versnelling $i", 30, null, 28..32))
                add(rest(90, "Rustig"))
            }
            add(rest(120, "Rust voor de test"))
            add(work("FTP-test", 1200, null, 24..28, BlockKind.TEST))
            add(BlockTemplate("Cooldown", BlockKind.COOLDOWN, 600, null, 16..20))
        },
    )

    /**
     * The 2 x 8 minute test, for good rowers: the warm-up and cool-down of the 20 minute test (no watt targets), two all-out blocks of 8 minutes ([BlockKind.TEST], no
     * target, so no "too hard" status) with ten easy minutes between them. FTP = the mean of the two block averages x 0.90 ([FtpTest8]).
     */
    val ftpTest8 = workout(
        FtpTest.EIGHT_MIN_ID, "FTP-test 2 x 8 min", WorkoutCategory.TEST,
        "Twee keer acht minuten zo hard mogelijk, met tien minuten rust ertussen. Het gemiddelde van je twee blokken maal 0,90 is je FTP. Begin niet te hard.",
        buildList {
            add(BlockTemplate("Warming-up", BlockKind.WARMUP, 8 * 60, null, 18..20))
            for (i in 1..3) {
                add(work("Versnelling $i", 30, null, 28..32))
                add(rest(90, "Rustig"))
            }
            add(rest(120, "Rust voor de test"))
            add(work("FTP-test", FtpTest8.BLOCK_SEC, null, 26..30, BlockKind.TEST))
            add(rest(600, "Rustig"))
            add(work("FTP-test", FtpTest8.BLOCK_SEC, null, 26..30, BlockKind.TEST))
            add(BlockTemplate("Cooldown", BlockKind.COOLDOWN, 600, null, 16..20))
        },
    )

    /**
     * The ramp test, the default FTP test: a 10 minute warm-up (no targets), a ramp of steps that only starts at a power found in the warm-up and ends when
     * the rower cannot go on, and a cool-down. The blocks here are a nominal picture for the cards; the ramp itself is run by `RampTestRunner`
     * (steps of 5 or 10 W, FTP = 0.75 x the best minute).
     */
    val rampTest = workout(
        RampProtocol.WORKOUT_ID, RampProtocol.NAME, WorkoutCategory.TEST,
        "Eerst tien minuten rustig opwarmen, dan elke minuut een stapje zwaarder tot je niet meer kunt. Je ziet pas tijdens de test bij welk vermogen je zit. De uitkomst is 75 procent van je beste minuut.",
        RampProtocol.warmupBlocks.map { BlockTemplate(it.name, it.kind, it.durationSec, null, null) } +
            BlockTemplate("Ramp, tot je niet meer kunt", BlockKind.TEST, 600, null, null) +
            BlockTemplate(RampProtocol.cooldownBlock.name, BlockKind.COOLDOWN, RampProtocol.cooldownBlock.durationSec, null, null),
        openEnded = true,
    )

    // ---- short (at most 30 minutes)
    val drempel2x8 = workout(
        "drempel-2x8", "Drempel 2×8", WorkoutCategory.DREMPEL,
        "Twee blokken van 8 minuten op drempelvermogen met 3 minuten rust. Een volwaardige drempeltraining in een half uur.",
        listOf(warmup(7)) + repeats(2, "Drempel", 480, PowerPctFtp(95, 102), 24..26, 180) + cooldown(4),
    )
    val interval5x2 = workout(
        "interval-5x2", "Interval 5×2", WorkoutCategory.INTERVAL,
        "Vijf keer 2 minuten hard met 2 minuten rust. Verdeel je kracht zodat de laatste net zo goed gaat als de eerste.",
        listOf(warmup(8)) + repeats(5, "Interval", 120, PowerPctFtp(108, 118), 28..30, 120) + cooldown(4),
    )
    val interval8x1 = workout(
        "interval-8x1", "Interval 8×1", WorkoutCategory.INTERVAL,
        "Acht keer 1 minuut stevig met 1 minuut rust. Kort, overzichtelijk en goed voor je tempogevoel.",
        listOf(warmup(8)) + repeats(8, "Interval", 60, PowerPctFtp(115, 125), 28..32, 60) + cooldown(4),
    )
    val kortePiramide = workout(
        "korte-piramide-1-2-3-2-1", "Korte piramide 1-2-3-2-1", WorkoutCategory.INTERVAL,
        "Blokken van 1, 2, 3, 2 en 1 minuut boven je drempel. De rust groeit mee met de inspanning.",
        listOf(warmup(8)) + series("Interval", listOf(60, 120, 180, 120, 60), listOf(60, 90, 90, 60), { PowerPctFtp(105, 115) }) { 26..30 } + cooldown(4),
    )
    val techniekLaagTempo = workout(
        "techniek-laag-tempo", "Techniek op laag tempo", WorkoutCategory.DUUR,
        "Vier blokken van 4 minuten met weinig halen en veel druk per haal. Let op de volgorde: benen, rug, armen.",
        listOf(warmup(5, 45, 60)) + repeats(4, "Duur", 240, PowerPctFtp(60, 70), 16..18, 60) + cooldown(4),
    )
    val duur25 = workout(
        "duur-25", "Duur 25", WorkoutCategory.DUUR,
        "Een kwartier gelijkmatig op duurvermogen, met warming-up en cooldown. Voor een drukke dag.",
        listOf(warmup(5, 45, 60), duur("Duur", 900, spm = 18..22), cooldown(5)),
    )

    // ---- 30 to 45 minutes
    val tempopiramide = workout(
        "tempopiramide", "Tempopiramide", WorkoutCategory.DUUR,
        "Blokken van 3 minuten op 18, 20, 22, 24, 22, 20 en 18 halen per minuut. Alleen het tempo telt; het vermogen kies je zelf.",
        listOf(warmup(8)) + tempoSteps(180, listOf(18, 20, 22, 24, 22, 20, 18)) + cooldown(5),
    )
    val tempokameel = workout(
        "tempokameel", "Tempokameel", WorkoutCategory.DUUR,
        "Een piramide met twee bulten: blokken van 2 minuten van 18 tot 24 halen, even terug en weer omhoog. Het vermogen is vrij.",
        listOf(warmup(8)) + tempoSteps(120, listOf(18, 20, 22, 24, 22, 20, 22, 24, 22, 20, 18)) + cooldown(5),
    )
    val drempel4x5 = workout(
        "drempel-4x5", "Drempel 4×5", WorkoutCategory.DREMPEL,
        "Vier blokken van 5 minuten op of net boven je drempel met 2 minuten rust.",
        listOf(warmup(10)) + repeats(4, "Drempel", 300, PowerPctFtp(98, 105), 24..28, 120) + cooldown(5),
    )
    val interval5x4 = workout(
        "interval-5x4", "Interval 5×4", WorkoutCategory.INTERVAL,
        "Vijf keer 4 minuten boven je drempel met 3 minuten rust. Lang en zwaar; begin beheerst.",
        listOf(warmup(8)) + repeats(5, "Interval", 240, PowerPctFtp(103, 110), 26..28, 180) + cooldown(5),
    )
    val duur40Tempowissels = workout(
        "duur-40-tempowissels", "Duur 40 met tempowissels", WorkoutCategory.DUUR,
        "Zes keer 3 minuten rustig en 2 minuten vlotter, achter elkaar door. Houdt een duurtraining levendig.",
        listOf(warmup(5, 45, 60)) + (1..6).flatMap { listOf(duur("Duur $it", 180, 60..68), work("Tempo", 120, PowerPctFtp(75, 83), 22..24)) } + cooldown(5),
    )
    val voorbereiding2km = workout(
        "2km-voorbereiding", "2 km-voorbereiding", WorkoutCategory.INTERVAL,
        "Zes keer 2 minuten op het vermogen van je 2000 meter met 2 minuten rust. Went je aan het wedstrijdtempo.",
        listOf(warmup(10)) + repeats(6, "Interval", 120, PowerPctFtp(110, 118), 28..32, 120) + cooldown(6),
    )

    // ---- 45 to 60 minutes
    val duur2x20 = workout(
        "duur-2x20", "Duur 2×20", WorkoutCategory.DUUR,
        "Twee blokken van 20 minuten op duurvermogen met 2 minuten om even te drinken.",
        listOf(warmup(5, 45, 60)) + repeats(2, "Duur", 1200, PowerPctFtp(62, 72), 18..20, 120) + cooldown(5),
    )
    val drempel3x12 = workout(
        "drempel-3x12", "Drempel 3×12", WorkoutCategory.DREMPEL,
        "Drie blokken van 12 minuten net onder je drempel met 3 minuten rust. Gelijkmatig is hier belangrijker dan hard.",
        listOf(warmup(10)) + repeats(3, "Drempel", 720, PowerPctFtp(92, 100), 22..26, 180) + cooldown(5),
    )
    val overUnders5x6 = workout(
        "over-unders-5x6", "Over-unders 5×6", WorkoutCategory.INTERVAL,
        "Vijf reeksen van 6 minuten: 4 minuten net onder je drempel en 2 minuten erboven, met 3 minuten rust.",
        listOf(warmup(8)) + (1..5).flatMap { i ->
            buildList {
                add(work("Onder $i", 240, PowerPctFtp(90, 95), 24..26))
                add(work("Over $i", 120, PowerPctFtp(105, 110), 26..28))
                if (i < 5) add(rest(180))
            }
        } + cooldown(5),
    )
    val ladder = workout(
        "ladder-1-5-1", "Ladder 1-2-3-4-5-4-3-2-1", WorkoutCategory.INTERVAL,
        "Van 1 minuut omhoog tot 5 en weer terug, met 90 seconden rust. De korte blokken gaan harder dan de lange.",
        listOf(warmup(8)) + series("Interval", listOf(60, 120, 180, 240, 300, 240, 180, 120, 60), List(8) { 90 }, { sec ->
            when {
                sec <= 120 -> PowerPctFtp(110, 118)
                sec == 180 -> PowerPctFtp(105, 112)
                else -> PowerPctFtp(98, 105)
            }
        }) { if (it <= 180) 26..30 else 24..28 } + cooldown(5),
    )
    val duur55Versnellingen = workout(
        "duur-55-versnellingen", "Duur 55 met versnellingen", WorkoutCategory.DUUR,
        "Een lange duurtraining met elke 5 minuten een versnelling van 30 seconden. Daarna direct weer rustig.",
        listOf(warmup(5, 45, 60)) + (1..9).flatMap {
            listOf(duur("Duur $it", 270, 62..70), work("Versnelling", 30, PowerPctFtp(110, 125), 28..32))
        } + cooldown(5),
    )

    // ---- longer than an hour
    val langeDuur75 = workout(
        "lange-duur-75", "Lange duur 75", WorkoutCategory.DUUR,
        "65 minuten aaneengesloten in hartslagzone 2. Rustig beginnen en zorg dat er water klaarstaat.",
        listOf(warmup(5, 45, 60), work("Duur", 3900, HeartRateZone(2), 18..20), cooldown(5)),
    )
    val langeDuur90 = workout(
        "lange-duur-90", "Lange duur 90", WorkoutCategory.DUUR,
        "80 minuten in hartslagzone 2. Alleen als een uur al vertrouwd voelt; drink onderweg.",
        listOf(warmup(5, 45, 60), work("Duur", 4800, HeartRateZone(2), 18..20), cooldown(5)),
    )
    val duur3x20 = workout(
        "duur-3x20", "Duur 3×20", WorkoutCategory.DUUR,
        "Drie blokken van 20 minuten op duurvermogen met 2 minuten pauze om te drinken.",
        listOf(warmup(8, 45, 60)) + repeats(3, "Duur", 1200, PowerPctFtp(60, 70), 18..20, 120) + cooldown(5),
    )
    val drempel3x15 = workout(
        "drempel-3x15", "Drempel 3×15", WorkoutCategory.DREMPEL,
        "Drie blokken van 15 minuten iets onder je drempel met 4 minuten rust. De langste drempeltraining.",
        listOf(warmup(10)) + repeats(3, "Drempel", 900, PowerPctFtp(88, 95), 22..24, 240) + cooldown(5),
    )
    val duur70Tempoblokken = workout(
        "duur-70-tempoblokken", "Duur 70 met tempoblokken", WorkoutCategory.DUUR,
        "Rustig duurwerk met drie blokken van 5 minuten op tempo. Na elk tempoblok weer terug naar ontspannen halen.",
        listOf(warmup(8, 45, 60)) + (1..3).flatMap {
            listOf(duur("Duur $it", 720, 60..70), work("Tempo", 300, PowerPctFtp(78, 85), 22..24))
        } + duur("Duur 4", 360, 60..70) + cooldown(5),
    )

    // ---- endurance intervals
    val duurinterval3x6 = workout(
        "duurinterval-3x6", "Duurinterval 3×6", WorkoutCategory.INTERVAL,
        "Drie blokken van 6 minuten tussen duur en tempo met 2 minuten rust. Een goede eerste intervaltraining.",
        listOf(warmup(5)) + repeats(3, "Duur", 360, PowerPctFtp(75, 83), 20..22, 120) + cooldown(3),
    )
    val duurinterval5x5 = workout(
        "duurinterval-5x5", "Duurinterval 5×5", WorkoutCategory.INTERVAL,
        "Vijf blokken van 5 minuten tussen duur en tempo met 2 minuten rust.",
        listOf(warmup(5)) + repeats(5, "Duur", 300, PowerPctFtp(75, 83), 20..22, 120) + cooldown(3),
    )
    val duurinterval6x6 = workout(
        "duurinterval-6x6", "Duurinterval 6×6", WorkoutCategory.INTERVAL,
        "Zes blokken van 6 minuten stevig duurwerk met 2 minuten rust.",
        listOf(warmup(5)) + repeats(6, "Duur", 360, PowerPctFtp(72, 80), 20..22, 120) + cooldown(3),
    )
    val duurinterval3x15 = workout(
        "duurinterval-3x15", "Duurinterval 3×15", WorkoutCategory.INTERVAL,
        "Drie blokken van 15 minuten op duurvermogen met 3 minuten rust.",
        listOf(warmup(6)) + repeats(3, "Duur", 900, PowerPctFtp(70, 78), 20..22, 180) + cooldown(5),
    )

    // ---- short tempo work (used by the training plans)
    val kennismakingTempo3x4 = workout(
        "kennismaking-tempo-3x4", "Kennismaking tempo 3×4", WorkoutCategory.DREMPEL,
        "Drie korte blokken van 4 minuten net onder tempo met 2 minuten rust. Een eerste kennismaking met steviger roeien.",
        listOf(warmup(6)) + repeats(3, "Tempo", 240, PowerPctFtp(75, 85), 20..22, 120) + cooldown(2),
    )
    val rustigTempo3x5 = workout(
        "rustig-tempo-3x5", "Rustig tempo 3×5", WorkoutCategory.DREMPEL,
        "Drie blokken van 5 minuten op rustig tempovermogen met 2 minuten rust.",
        listOf(warmup(6)) + repeats(3, "Tempo", 300, PowerPctFtp(80, 88), 20..22, 120) + cooldown(5),
    )
    val duur30Tempowissels = workout(
        "duur-30-tempowissels", "Duur 30 met tempowissels", WorkoutCategory.DUUR,
        "Vier keer 3 minuten rustig en 2 minuten vlotter, achter elkaar door. Een half uur met afwisseling.",
        listOf(warmup(5, 45, 60)) + (1..4).flatMap { listOf(duur("Duur $it", 180, 60..70), work("Tempo", 120, PowerPctFtp(75, 82), 22..22)) } + cooldown(5),
    )

    // ---- more choice within half an hour (used by the training plans)
    val duurinterval2x10 = workout(
        "duurinterval-2x10", "Duurinterval 2×10", WorkoutCategory.INTERVAL,
        "Twee blokken van 10 minuten stevig duurwerk met 2 minuten rust. Lange stukken in een half uur.",
        listOf(warmup(5)) + repeats(2, "Duur", 600, PowerPctFtp(72, 80), 20..22, 120) + cooldown(3),
    )
    val duurinterval4x5 = workout(
        "duurinterval-4x5", "Duurinterval 4×5", WorkoutCategory.INTERVAL,
        "Vier blokken van 5 minuten tussen duur en tempo met steeds 1 minuut rust.",
        listOf(warmup(4)) + repeats(4, "Duur", 300, PowerPctFtp(75, 83), 20..22, 60) + cooldown(3),
    )
    val rustigePiramide = workout(
        "rustige-piramide-4-6-4", "Rustige piramide 4-6-4", WorkoutCategory.DUUR,
        "Blokken van 4, 6 en 4 minuten op duurvermogen; het middelste blok gaat iets steviger.",
        listOf(
            warmup(6, 45, 60), duur("Duur 1", 240, 65..72), rest(90), duur("Duur 2", 360, 70..78, 20..22), rest(90), duur("Duur 3", 240, 65..72),
            cooldown(5),
        ),
    )
    val slagtempoLadder = workout(
        "slagtempo-ladder-18-22", "Slagtempo-ladder 18-20-22", WorkoutCategory.DUUR,
        "Twee keer omhoog van 18 naar 22 halen per minuut, in blokken van 3 minuten. Het vermogen is vrij.",
        listOf(warmup(6)) + tempoSteps(180, listOf(18, 20, 22, 18, 20, 22)) + cooldown(4),
    )
    val duur30Versnellingen = workout(
        "duur-30-versnellingen", "Duur 30 met versnellingen", WorkoutCategory.DUUR,
        "Rustig duurwerk met na elke paar minuten een korte, lichte versnelling van 30 seconden.",
        listOf(warmup(5, 45, 60)) + (1..4).flatMap {
            listOf(duur("Duur $it", 270, 60..68), work("Versnelling", 30, PowerPctFtp(100, 112), 26..28))
        } + cooldown(5),
    )
    val drempel3x6 = workout(
        "drempel-3x6", "Drempel 3×6", WorkoutCategory.DREMPEL,
        "Drie blokken van 6 minuten op drempelvermogen met 2 minuten rust.",
        listOf(warmup(5)) + repeats(3, "Drempel", 360, PowerPctFtp(95, 102), 24..26, 120) + cooldown(3),
    )
    val drempel4x4 = workout(
        "drempel-4x4", "Drempel 4×4", WorkoutCategory.DREMPEL,
        "Vier blokken van 4 minuten op of net boven je drempel met 2 minuten rust.",
        listOf(warmup(5)) + repeats(4, "Drempel", 240, PowerPctFtp(98, 105), 24..28, 120) + cooldown(3),
    )
    val drempel2x10 = workout(
        "drempel-2x10", "Drempel 2×10", WorkoutCategory.DREMPEL,
        "Twee blokken van 10 minuten net onder je drempel met 2 minuten rust. Gelijkmatig volhouden.",
        listOf(warmup(5)) + repeats(2, "Drempel", 600, PowerPctFtp(92, 100), 22..26, 120) + cooldown(3),
    )

    // ---- HIIT
    val hiit1515 = workout(
        "hiit-15-15", "15/15 intervallen", WorkoutCategory.HIIT,
        "Twee reeksen van 15 keer 15 seconden hard en 15 seconden rust, met een pauze ertussen.",
        listOf(warmup(8)) + hiitSets(2, 15, 15, 15, 150, PowerPctFtp(130, 150), 30..34) + cooldown(3),
    )
    val hiit204060 = workout(
        "hiit-20-40-60", "20-40-60", WorkoutCategory.HIIT,
        "Vier rondes van 20, 40 en 60 seconden hard, steeds met evenveel rust. Hoe korter, hoe harder.",
        listOf(warmup(8)) + hiitSet(
            List(4) { listOf(20, 40, 60) }.flatten(), List(4) { listOf(20, 40, 60) }.flatten().dropLast(1),
            { sec -> if (sec == 20) PowerPctFtp(140, 160) else if (sec == 40) PowerPctFtp(125, 140) else PowerPctFtp(115, 125) }, 28..34,
        ) + cooldown(5),
    )
    val hiit4020 = workout(
        "hiit-40-20", "40/20 intervallen", WorkoutCategory.HIIT,
        "Drie reeksen van 7 keer 40 seconden hard en 20 seconden rust. De rust is kort: doseer.",
        listOf(warmup(7)) + hiitSets(3, 7, 40, 20, 150, PowerPctFtp(115, 130), 28..32) + cooldown(3),
    )
    val hiit3030 = workout(
        "hiit-30-30", "30/30 intervallen", WorkoutCategory.HIIT,
        "Twee reeksen van 12 keer 30 seconden hard en 30 seconden rust, met 3 minuten pauze ertussen.",
        listOf(warmup(8)) + hiitSets(2, 12, 30, 30, 180, PowerPctFtp(120, 140), 28..32) + cooldown(4),
    )
    val noorseMethode = workout(
        "noorse-4x4", "Noorse methode 4×4", WorkoutCategory.HIIT,
        "Vier keer 4 minuten zwaar met 3 minuten rust: de bekende Noorse intervallen. Aan het eind van elk blok hijg je flink.",
        listOf(warmup(10)) + repeats(4, "Interval", 240, PowerPctFtp(105, 115), 26..30, 180) + cooldown(5),
    )

    // ---- distance
    val afstand8x500 = workout(
        "afstand-8x500", "8×500 m", WorkoutCategory.AFSTAND,
        "Acht keer 500 meter stevig met 2 minuten rust. De klassieker voor je 2000 meter.",
        listOf(warmup(10)) + distanceRepeats(8, 500, PowerPctFtp(108, 118), 28..32, 120) + cooldown(5),
    )
    val afstand5x1000 = workout(
        "afstand-5x1000", "5×1000 m", WorkoutCategory.AFSTAND,
        "Vijf keer 1000 meter net boven je drempel met 3 minuten rust.",
        listOf(warmup(10)) + distanceRepeats(5, 1000, PowerPctFtp(100, 108), 26..30, 180) + cooldown(5),
    )
    val afstand3x2000 = workout(
        "afstand-3x2000", "3×2000 m", WorkoutCategory.AFSTAND,
        "Drie keer 2000 meter op drempelvermogen met 4 minuten rust. Houd elke 500 meter gelijk.",
        listOf(warmup(10)) + distanceRepeats(3, 2000, PowerPctFtp(95, 102), 24..28, 240) + cooldown(5),
    )
    val afstandLadder = workout(
        "ladder-250-1000", "Ladder 250-1000-250 m", WorkoutCategory.AFSTAND,
        "250, 500, 750 en 1000 meter en weer terug. Hoe langer het stuk, hoe beheerster je start.",
        listOf(warmup(10)) + listOf(250, 500, 750, 1000, 750, 500, 250).let { distances ->
            val rests = listOf(60, 90, 150, 180, 120, 60)
            distances.flatMapIndexed { i, m ->
                val pct = when (m) {
                    250 -> PowerPctFtp(115, 125)
                    500 -> PowerPctFtp(110, 118)
                    750 -> PowerPctFtp(105, 112)
                    else -> PowerPctFtp(100, 108)
                }
                buildList {
                    add(meters("Interval ${i + 1}", m, pct, if (m <= 500) 28..32 else 26..30))
                    if (i < distances.lastIndex) add(rest(rests[i]))
                }
            }
        } + cooldown(5),
    )
    val tijdrit2000 = workout(
        "2000m-op-tijd", "2000 m op tijd", WorkoutCategory.AFSTAND,
        "De bekende test: 2000 meter zo snel mogelijk. Start niet te hard en bewaar iets voor de laatste 500 meter.",
        listOf(
            warmup(10), rest(120),
            meters("Op tijd", 2000, null, 28..34, BlockKind.TEST, estimatePctFtp = 115),
            cooldown(8),
        ),
    )
    val afstand5km = workout(
        "afstand-5km", "5 km", WorkoutCategory.AFSTAND,
        "Vijf kilometer stevig en gelijkmatig. Neem je tijd om in je ritme te komen.",
        listOf(warmup(8), meters("Afstand", 5000, PowerPctFtp(90, 98), 24..28), cooldown(5)),
    )
    val afstand10km = workout(
        "afstand-10km", "10 km", WorkoutCategory.AFSTAND,
        "Tien kilometer op een vermogen dat je lang volhoudt. Een duurrit met een duidelijke finish.",
        listOf(warmup(8), meters("Afstand", 10000, PowerPctFtp(80, 88), 22..24), cooldown(5)),
    )

    // ---- long-distance races (used only by the long-distance plan, see PlanClass.LongRace)

    /**
     * One hour-or-less spell of rowing, as the turns of a long race. [min] is the rowing time, warm-up and cool-down included: the plan counts rowing
     * minutes per person. From [STAND_FROM_MIN] minutes on there is a short break halfway to stand up, on top of the rowing time.
     */
    private fun longSpell(min: Int): WorkoutTemplate {
        val steady = (min - SPELL_WARMUP_MIN - SPELL_COOLDOWN_MIN) * 60
        val middle = if (min < STAND_FROM_MIN) {
            listOf(duur("Duur", steady, 60..70, 18..22))
        } else {
            listOf(duur("Duur 1", steady / 2, 60..70, 18..22), rest(STAND_SEC), duur("Duur 2", steady - steady / 2, 60..70, 18..22))
        }
        val stand = if (min < STAND_FROM_MIN) "" else " Halverwege sta je even op voor je rug."
        return workout(
            longSpellId(min), "Lang blok $min min", WorkoutCategory.DUUR,
            "Een beurt van $min minuten rustig duurroeien, zoals op een lange tocht. Houd het tempo laag en de haal lang.$stand",
            listOf(warmup(SPELL_WARMUP_MIN)) + middle + cooldown(SPELL_COOLDOWN_MIN),
        )
    }

    /** The rowing minutes there is a long spell workout for. */
    val longSpellMinutes: List<Int> = (20..60 step 5).toList()

    fun longSpellId(min: Int): String = "lang-blok-$min"

    /** The rowing minutes of a long spell workout, or null if [workoutId] is something else. */
    fun longSpellMinutesOf(workoutId: String): Int? = longSpellMinutes.firstOrNull { longSpellId(it) == workoutId }

    private const val SPELL_WARMUP_MIN = 4
    private const val SPELL_COOLDOWN_MIN = 3
    private const val STAND_FROM_MIN = 40
    private const val STAND_SEC = 150

    private val longSpells: List<WorkoutTemplate> = longSpellMinutes.map(::longSpell)

    private fun strength(n: Int, min: Int, restSec: Int) = workout(
        "kracht-${n}x$min", "Kracht $n×$min", WorkoutCategory.DREMPEL,
        "$n blokken van $min minuten met een laag tempo (16 tot 18) en een stevige haal: kracht uit je benen, rug recht. Stop bij pijn in je rug.",
        listOf(warmup(10)) + repeats(n, "Interval", min * 60, PowerPctFtp(75, 85), 16..18, restSec) + cooldown(5),
    )

    /** Heavy rowing at a low stroke rate, in the order the long-distance plan steps through them. */
    val strengthWorkouts: List<WorkoutTemplate> = listOf(strength(4, 4, 120), strength(5, 5, 120), strength(4, 8, 150), strength(3, 12, 180))

    val all: List<WorkoutTemplate> = listOf(
        duurtraining3x10, rustigDuur30, duur45, langeDuur60,
        tempotraining4x6, drempel3x8, drempel2x15,
        pyramide4x4, interval6x3, overUnders4x5, interval10x1,
        sprint8x30, sprint10x20, tabata,
        herstelroeien20, losroeien15,
        duur25, duur30Tempowissels, techniekLaagTempo, tempopiramide, tempokameel, duur40Tempowissels, duur2x20, duur55Versnellingen, duur70Tempoblokken,
        duur3x20, langeDuur75, langeDuur90,
        kennismakingTempo3x4, rustigTempo3x5, drempel2x8, drempel4x5, drempel3x12, drempel3x15,
        interval5x2, interval8x1, kortePiramide, interval5x4, voorbereiding2km, overUnders5x6, ladder,
        duurinterval3x6, duurinterval5x5, duurinterval6x6, duurinterval3x15,
        duurinterval2x10, duurinterval4x5, rustigePiramide, slagtempoLadder, duur30Versnellingen, drempel3x6, drempel4x4, drempel2x10,
        hiit1515, hiit204060, hiit4020, hiit3030, noorseMethode,
        afstand8x500, afstand5x1000, afstand3x2000, afstandLadder, tijdrit2000, afstand5km, afstand10km,
        rampTest, ftpTest8, ftpTest20,
    ) + longSpells + strengthWorkouts

    fun byId(id: String): WorkoutTemplate? = all.firstOrNull { it.id == id }

    fun byCategory(category: WorkoutCategory): List<WorkoutTemplate> = all.filter { it.category == category }
}
