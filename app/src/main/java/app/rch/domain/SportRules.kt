package app.rch.domain

/** What the big number on the recording screen shows (SPEC §5). */
enum class MainMetric { PACE, SPEED }

/**
 * Recording rules for one sport (SPEC §5). Speeds are in m/s.
 *
 * Moving is detected the same way for every sport, so moving time always exists; only running and
 * cycling also pause the recording itself while not moving ([autoPause]).
 */
data class SportRules(
    val gpsIntervalMs: Long,
    val autoPause: Boolean,
    /** Moving stops after the speed stays below this for [stopDelayMs]. */
    val stopBelow: Double,
    /** Moving starts again as soon as the speed is above this. */
    val moveAbove: Double,
    val stopDelayMs: Long,
    /** A jump faster than this between two fixes is a GPS error. */
    val maxSpeed: Double,
    val splitMeters: Int,
    val countSteps: Boolean,
    val showCadence: Boolean,
    val metric: MainMetric,
    /** Window for the current pace or speed on the recording screen. */
    val currentWindowMs: Long,
)

val Sport.rules: SportRules
    get() = when (this) {
        Sport.RUN -> SportRules(
            gpsIntervalMs = 1_000, autoPause = true, stopBelow = 0.5, moveAbove = 1.0, stopDelayMs = 4_000,
            maxSpeed = 12.0, splitMeters = 1_000, countSteps = true, showCadence = true,
            metric = MainMetric.PACE, currentWindowMs = 20_000,
        )
        Sport.RIDE -> SportRules(
            gpsIntervalMs = 1_000, autoPause = true, stopBelow = 1.0, moveAbove = 2.0, stopDelayMs = 4_000,
            maxSpeed = 35.0, splitMeters = 5_000, countSteps = false, showCadence = false,
            metric = MainMetric.SPEED, currentWindowMs = 10_000,
        )
        Sport.HIKE -> SportRules(
            gpsIntervalMs = 3_000, autoPause = false, stopBelow = 0.25, moveAbove = 0.45, stopDelayMs = 15_000,
            maxSpeed = 8.0, splitMeters = 1_000, countSteps = true, showCadence = false,
            metric = MainMetric.PACE, currentWindowMs = 30_000,
        )
    }

/** Fixes with a worse accuracy than this are dropped (SPEC §5). */
const val MAX_ACCURACY_M = 25f
