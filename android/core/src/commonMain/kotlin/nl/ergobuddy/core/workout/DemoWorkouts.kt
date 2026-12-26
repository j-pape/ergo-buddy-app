package nl.ergobuddy.core.workout

/** Built-in workouts. Block names are user-visible content (Dutch), like a workout a user would create. */
object DemoWorkouts {
    /** The FTP of the demo user (the numbers of the designs). The app resolves with this when there is no profile or no workout is named. */
    val DEMO_FTP = nl.ergobuddy.core.profile.EffectiveFtp(200, estimated = false)

    /**
     * Fixed demo (absolute targets for FTP 200 W, max HR 185; the library's "Pyramide 4×4" has the same block shape with relative targets).
     * "Pyramide 4×4"-like demo matching the designs; exercises all target types: power (warm-up and two intervals), a split block and a heart rate block.
     * Total 34 minutes.
     */
    val pyramid: Workout = Workout(
        name = "Pyramide 4×4",
        blocks = listOf(
            Block("Warming-up", BlockKind.WARMUP, BlockDuration.Time(300), Target.Power(110, 140), 18..20),
            Block("Drempel 1", BlockKind.INTERVAL, BlockDuration.Time(240), Target.Power(210, 230), 24..26),
            Block("Rust", BlockKind.REST, BlockDuration.Time(120)),
            Block("Drempel 2", BlockKind.INTERVAL, BlockDuration.Time(240), Target.Power(210, 230), 24..26),
            Block("Rust", BlockKind.REST, BlockDuration.Time(120)),
            Block("Tempo", BlockKind.INTERVAL, BlockDuration.Time(240), Target.Split(110, 114), 22..24),
            Block("Rust", BlockKind.REST, BlockDuration.Time(120)),
            Block("Duur", BlockKind.INTERVAL, BlockDuration.Time(360), Target.HeartRate(140, 150), 18..20),
            Block("Cooldown", BlockKind.COOLDOWN, BlockDuration.Time(300), Target.Power(80, 110)),
        ),
    )
}
