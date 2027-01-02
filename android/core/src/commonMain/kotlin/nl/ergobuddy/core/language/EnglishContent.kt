package nl.ergobuddy.core.language

import nl.ergobuddy.core.bingo.BingoNames
import nl.ergobuddy.core.game.SoloGameNames
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceNames
import nl.ergobuddy.core.slingshot.SlingshotNames
import nl.ergobuddy.core.workout.library.WorkoutLibrary

// The approved British English names and descriptions of the built-in content. The wording is the owner's: do not rewrite it here.

private val englishWorkouts: Map<String, WorkoutText> = mapOf(
    "duurtraining-3x10" to WorkoutText("Steady state 3×10", "Three 10-minute blocks in heart rate zone 2 with short rests in between. Easy and even; you should be able to talk."),
    "rustig-duur-30" to WorkoutText("Easy steady state 30 min", "One easy 20-minute block in heart rate zone 2. Ideal for a short, gentle training day."),
    "duur-45" to WorkoutText("Steady state 45 min", "One continuous 35-minute block at steady-state power (zone 2 to the bottom of tempo). Builds your base."),
    "lange-duur-60" to WorkoutText("Long steady state 60 min", "An hour of rowing, 50 minutes of it in heart rate zone 2. Keep it easy and watch your technique."),
    "tempotraining-4x6" to WorkoutText("Tempo session 4×6", "Four 6-minute blocks at tempo split (zone 3, about 85 to 95 % FTP), with 2 minutes' rest. Your target is a set split."),
    "drempel-3x8" to WorkoutText("Threshold 3×8", "Three 8-minute blocks at threshold power (95 to 102 % FTP) with 3 minutes' rest. Hard but manageable."),
    "drempel-2x15" to WorkoutText("Threshold 2×15", "Two long 15-minute blocks just under your threshold (90 to 100 % FTP) with 4 minutes' rest. Teaches you to hold it evenly."),
    "pyramide-4x4" to WorkoutText("Pyramid 4×4", "A varied session of four blocks of 4 to 6 minutes: threshold power twice, then a tempo split and a heart rate block."),
    "interval-6x3" to WorkoutText("Intervals 6×3", "Six times 3 minutes at VO2max power (105 to 115 % FTP) with 2 minutes' rest. Tough, but short enough to stick with."),
    "over-unders-4x5" to WorkoutText("Over-unders 4×5", "Four 5-minute sets: 3 minutes just under your threshold, then 2 minutes above it. Teaches you to row on when you're tired."),
    "interval-10x1" to WorkoutText("Intervals 10×1", "Ten times 1 minute hard (115 to 125 % FTP) with 1 minute's rest. Short and punchy; good for your top-end power."),
    "sprint-8x30" to WorkoutText("Sprint 8×30 sec", "Eight 30-second sprints with 90 seconds' rest. Give it everything in the sprint; take the rest properly."),
    "sprint-10x20" to WorkoutText("Sprint 10×20 sec", "Ten explosive 20-second sprints with 100 seconds' rest. Quick start, high rate."),
    "tabata-roeien" to WorkoutText("Rowing Tabata", "Two rounds of 8 times 20 seconds flat out and 10 seconds' rest, with 4 minutes' rest between rounds. Very hard."),
    "herstelroeien-20" to WorkoutText("Recovery row 20 min", "Very easy rowing to loosen your legs after a hard day. Keep the power low and the rate gentle."),
    "losroeien-15" to WorkoutText("Light paddle 15 min", "A short, easy quarter of an hour to get moving without any strain. Good after a rest day or a race."),
    "drempel-2x8" to WorkoutText("Threshold 2×8", "Two 8-minute blocks at threshold power with 3 minutes' rest. A proper threshold session in half an hour."),
    "interval-5x2" to WorkoutText("Intervals 5×2", "Five times 2 minutes hard with 2 minutes' rest. Pace yourself so the last one goes as well as the first."),
    "interval-8x1" to WorkoutText("Intervals 8×1", "Eight times 1 minute firm with 1 minute's rest. Short, simple and good for your feel for pace."),
    "korte-piramide-1-2-3-2-1" to WorkoutText("Short pyramid 1-2-3-2-1", "Blocks of 1, 2, 3, 2 and 1 minute above your threshold. The rest grows with the effort."),
    "techniek-laag-tempo" to WorkoutText("Low-rate technique", "Four 4-minute blocks with few strokes and plenty of pressure on each. Mind the sequence: legs, back, arms."),
    "duur-25" to WorkoutText("Steady state 25", "A quarter of an hour at an even steady-state power, with warm-up and cool-down. For a busy day."),
    "tempopiramide" to WorkoutText("Rate pyramid", "3-minute blocks at 18, 20, 22, 24, 22, 20 and 18 strokes a minute. Only the rate counts; you choose the power."),
    "tempokameel" to WorkoutText("Rate camel", "A pyramid with two humps: 2-minute blocks from 18 up to 24 strokes, back a bit and up again. Power is free."),
    "drempel-4x5" to WorkoutText("Threshold 4×5", "Four 5-minute blocks at or just above your threshold with 2 minutes' rest."),
    "interval-5x4" to WorkoutText("Intervals 5×4", "Five times 4 minutes above your threshold with 3 minutes' rest. Long and hard; start with control."),
    "duur-40-tempowissels" to WorkoutText("Steady state 40 with tempo changes", "Six times 3 minutes easy and 2 minutes quicker, straight through. Keeps a steady session lively."),
    "2km-voorbereiding" to WorkoutText("2k preparation", "Six times 2 minutes at your 2000 metre power with 2 minutes' rest. Gets you used to race pace."),
    "duur-2x20" to WorkoutText("Steady state 2×20", "Two 20-minute blocks at steady-state power with 2 minutes to have a drink."),
    "drempel-3x12" to WorkoutText("Threshold 3×12", "Three 12-minute blocks just under your threshold with 3 minutes' rest. Here, even matters more than hard."),
    "over-unders-5x6" to WorkoutText("Over-unders 5×6", "Five 6-minute sets: 4 minutes just under your threshold and 2 minutes above it, with 3 minutes' rest."),
    "ladder-1-5-1" to WorkoutText("Ladder 1-2-3-4-5-4-3-2-1", "From 1 minute up to 5 and back again, with 90 seconds' rest. The short blocks are harder than the long ones."),
    "duur-55-versnellingen" to WorkoutText("Steady state 55 with pick-ups", "A long steady session with a 30-second pick-up every 5 minutes. Straight back to easy afterwards."),
    "lange-duur-75" to WorkoutText("Long steady state 75", "65 minutes non-stop in heart rate zone 2. Start gently and have water ready."),
    "lange-duur-90" to WorkoutText("Long steady state 90", "80 minutes in heart rate zone 2. Only if an hour already feels familiar; drink as you go."),
    "duur-3x20" to WorkoutText("Steady state 3×20", "Three 20-minute blocks at steady-state power with a 2-minute break for a drink."),
    "drempel-3x15" to WorkoutText("Threshold 3×15", "Three 15-minute blocks a little under your threshold with 4 minutes' rest. The longest threshold session."),
    "duur-70-tempoblokken" to WorkoutText("Steady state 70 with tempo blocks", "Easy steady-state work with three 5-minute blocks at tempo. After each tempo block, back to relaxed rowing."),
    "duurinterval-3x6" to WorkoutText("Steady intervals 3×6", "Three 6-minute blocks between steady state and tempo with 2 minutes' rest. A good first interval session."),
    "duurinterval-5x5" to WorkoutText("Steady intervals 5×5", "Five 5-minute blocks between steady state and tempo with 2 minutes' rest."),
    "duurinterval-6x6" to WorkoutText("Steady intervals 6×6", "Six 6-minute blocks of firm steady-state work with 2 minutes' rest."),
    "duurinterval-3x15" to WorkoutText("Steady intervals 3×15", "Three 15-minute blocks at steady-state power with 3 minutes' rest."),
    "kennismaking-tempo-3x4" to WorkoutText("Intro to tempo 3×4", "Three short 4-minute blocks just under tempo with 2 minutes' rest. A first taste of firmer rowing."),
    "rustig-tempo-3x5" to WorkoutText("Gentle tempo 3×5", "Three 5-minute blocks at gentle tempo power with 2 minutes' rest."),
    "duur-30-tempowissels" to WorkoutText("Steady state 30 with tempo changes", "Four times 3 minutes easy and 2 minutes quicker, straight through. Half an hour with some variety."),
    "duurinterval-2x10" to WorkoutText("Steady intervals 2×10", "Two 10-minute blocks of firm steady-state work with 2 minutes' rest. Long pieces in half an hour."),
    "duurinterval-4x5" to WorkoutText("Steady intervals 4×5", "Four 5-minute blocks between steady state and tempo with 1 minute's rest each time."),
    "rustige-piramide-4-6-4" to WorkoutText("Gentle pyramid 4-6-4", "Blocks of 4, 6 and 4 minutes at steady-state power; the middle one is a bit firmer."),
    "slagtempo-ladder-18-22" to WorkoutText("Rate ladder 18-20-22", "Twice up from 18 to 22 strokes a minute, in 3-minute blocks. Power is free."),
    "duur-30-versnellingen" to WorkoutText("Steady state 30 with pick-ups", "Easy steady-state work with a short, light 30-second pick-up every few minutes."),
    "drempel-3x6" to WorkoutText("Threshold 3×6", "Three 6-minute blocks at threshold power with 2 minutes' rest."),
    "drempel-4x4" to WorkoutText("Threshold 4×4", "Four 4-minute blocks at or just above your threshold with 2 minutes' rest."),
    "drempel-2x10" to WorkoutText("Threshold 2×10", "Two 10-minute blocks just under your threshold with 2 minutes' rest. Hold it evenly."),
    "hiit-15-15" to WorkoutText("15/15 intervals", "Two sets of 15 times 15 seconds hard and 15 seconds' rest, with a break in between."),
    "hiit-20-40-60" to WorkoutText("20-40-60", "Four rounds of 20, 40 and 60 seconds hard, each with an equal rest. The shorter, the harder."),
    "hiit-40-20" to WorkoutText("40/20 intervals", "Three sets of 7 times 40 seconds hard and 20 seconds' rest. The rest is short: ration your effort."),
    "hiit-30-30" to WorkoutText("30/30 intervals", "Two sets of 12 times 30 seconds hard and 30 seconds' rest, with a 3-minute break in between."),
    "noorse-4x4" to WorkoutText("Norwegian 4×4", "Four times 4 minutes hard with 3 minutes' rest: the well-known Norwegian intervals. By the end of each block you'll be breathing hard."),
    "afstand-8x500" to WorkoutText("8×500 m", "Eight times 500 metres firm with 2 minutes' rest. The classic for your 2000 metres."),
    "afstand-5x1000" to WorkoutText("5×1000 m", "Five times 1000 metres just above your threshold with 3 minutes' rest."),
    "afstand-3x2000" to WorkoutText("3×2000 m", "Three times 2000 metres at threshold power with 4 minutes' rest. Keep every 500 metres the same."),
    "ladder-250-1000" to WorkoutText("Ladder 250-1000-250 m", "250, 500, 750 and 1000 metres and back again. The longer the piece, the more controlled your start."),
    "2000m-op-tijd" to WorkoutText("2000 m time trial", "The well-known test: 2000 metres as fast as you can. Don't go off too hard and save something for the last 500 metres."),
    "afstand-5km" to WorkoutText("5 km", "Five kilometres, firm and even. Take your time to find your rhythm."),
    "afstand-10km" to WorkoutText("10 km", "Ten kilometres at a power you can hold for a long time. A long paddle with a clear finish."),
    "ftp-test-20" to WorkoutText("FTP test 20 min", "Your average power times 0.95 is your FTP. Don't start too hard."),
    "ftp-test-8" to WorkoutText("FTP test 2 x 8 min", "Between the blocks you row easy for ten minutes. The average of your two blocks times 0.90 is your FTP. Don't start too hard."),
    "ramp-test" to WorkoutText("FTP test (ramp)", "Ten minutes' easy warm-up first, then a bit harder every minute until you can't go on. You only see during the test what power you're at. The result is 75 per cent of your best minute."),
    "kracht-4x4" to WorkoutText("Strength 4×4", "4 blocks of 4 minutes at a low rate (16 to 18) with a firm stroke: power from your legs, back straight. Stop if your back hurts."),
    "kracht-5x5" to WorkoutText("Strength 5×5", "5 blocks of 5 minutes at a low rate (16 to 18) with a firm stroke: power from your legs, back straight. Stop if your back hurts."),
    "kracht-4x8" to WorkoutText("Strength 4×8", "4 blocks of 8 minutes at a low rate (16 to 18) with a firm stroke: power from your legs, back straight. Stop if your back hurts."),
    "kracht-3x12" to WorkoutText("Strength 3×12", "3 blocks of 12 minutes at a low rate (16 to 18) with a firm stroke: power from your legs, back straight. Stop if your back hurts."),
)

private fun englishLongSpell(min: Int): WorkoutText {
    val stand = if (min < LONG_SPELL_STAND_FROM_MIN) "" else " Halfway through, stand up for a moment to give your back a break."
    return WorkoutText("Long block $min min", "A $min-minute spell of easy steady state, as on a long row. Keep the rate low and the stroke long.$stand")
}

private const val LONG_SPELL_STAND_FROM_MIN = 40

/** By canonical block name without its number. */
private val englishBlocks: Map<String, String> = mapOf(
    "Warming-up" to "Warm-up",
    "Cooldown" to "Cool-down",
    "Rust" to "Rest",
    "Rust tussen rondes" to "Rest between rounds",
    "Rust voor de test" to "Rest before the test",
    "Rustig" to "Easy",
    "Rustig inroeien" to "Easy rowing",
    "Gelijkmatig, je kunt nog praten" to "Steady, you can still talk",
    "Versnelling" to "Pick-up",
    "Duur" to "Steady state",
    "Tempo" to "Tempo",
    "Drempel" to "Threshold",
    "Interval" to "Interval",
    "Sprint" to "Sprint",
    "Tabata" to "Tabata",
    "Onder" to "Under",
    "Over" to "Over",
    "Herstel" to "Recovery",
    "Los" to "Light paddle",
    "Hard" to "Hard",
    "Op tijd" to "Time trial",
    "Afstand" to "Distance",
    "FTP-test" to "FTP test",
    "Ramp, tot je niet meer kunt" to "Ramp, until you can't go on",
    "Stap" to "Step",
    "Ronde" to "Round",
    "hard" to "hard",
    "rustig" to "easy",
)

internal val english: ContentTexts by lazy {
    val workouts = englishWorkouts +
        WorkoutLibrary.longSpellMinutes.associate { WorkoutLibrary.longSpellId(it) to englishLongSpell(it) } +
        // the races are called the same in both languages
        RaceCourse.ALL.associate { RaceNames.workoutId(it) to WorkoutText(RaceNames.sessionName(it)) } +
        mapOf(
            SoloGameNames.CLIMB_ID to WorkoutText("Uphill"),
            SoloGameNames.DIVE_ID to WorkoutText("Treasure Dive"),
            SoloGameNames.TUG_ID to WorkoutText("Tug of War"),
            SoloGameNames.COMMAND_ID to WorkoutText("Command"),
            SoloGameNames.KNOCKOUT_ID to WorkoutText("Knockout Race"),
            SlingshotNames.WORKOUT_ID to WorkoutText("Slingshot"),
            BingoNames.WORKOUT_ID to WorkoutText("Bingo"),
            RAMP_WARMUP_KEY to WorkoutText("Warm-up"),
            RAMP_COOLDOWN_KEY to WorkoutText("Cool-down"),
        )
    ContentTexts(workouts, englishBlocks)
}
