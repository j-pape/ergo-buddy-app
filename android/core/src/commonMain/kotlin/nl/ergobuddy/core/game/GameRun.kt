package nl.ergobuddy.core.game

import nl.ergobuddy.core.voice.Utterance

/**
 * One run of a game of the shared frame: the engine of the game and nothing else. The frame (countdown, clock, devices, effort, recording, result) calls it;
 * the scene of the game reads it to draw. Everything here is pure and keeps no clock of its own: time is always [update]'s `elapsedMs` since the start.
 */
interface GameRun {
    /** How long the game lasts at most, from the start (after the countdown). */
    val durationMs: Long

    /** True when the game ended by itself before [durationMs] (a game that can be lost). */
    val over: Boolean get() = false

    /** How long the end state stays on screen before the result comes. */
    val endHoldMs: Long get() = 1_500L

    /** Moves the game on to [elapsedMs] with the effort of the moment. Called about ten times a second and not before the start: cheap, and no allocation if it can be helped. */
    fun update(elapsedMs: Long, effort: Effort)

    /** How the game ended; [complete] is false when the rower stopped it. */
    fun outcome(complete: Boolean): GameOutcome

    /** What the coach says now, taken once; only lines that are in the table of spoken lines. */
    fun spoken(): List<Utterance> = emptyList()

    /** What the simulated rower does at [elapsedMs] (a share of the FTP), so that the demo rower plays too. */
    fun demoEffortPercent(elapsedMs: Long): Double = 75.0
}
