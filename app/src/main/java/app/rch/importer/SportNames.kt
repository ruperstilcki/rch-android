package app.rch.importer

import app.rch.domain.Sport

/** Sport names from Strava and from track files, mapped to RCH's three sports (SPEC §10.1). */
object SportNames {
    private val STRAVA = mapOf(
        "run" to Sport.RUN,
        "trail run" to Sport.RUN,
        "virtual run" to Sport.RUN,
        "ride" to Sport.RIDE,
        "mountain bike ride" to Sport.RIDE,
        "gravel ride" to Sport.RIDE,
        "e-bike ride" to Sport.RIDE,
        "e-mountain bike ride" to Sport.RIDE,
        "virtual ride" to Sport.RIDE,
        "hike" to Sport.HIKE,
    )

    /** Strava's activity type ("Trail Run", "TrailRun"); null for the ones RCH skips. */
    fun strava(type: String): Sport? {
        val words = type.trim().replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase().replace('_', ' ')
        return STRAVA[words] ?: STRAVA[words.replace("ebike", "e-bike")]
    }

    /**
     * A sport as a GPX `<type>` or a TCX `Sport` names it: "running", "trail_running", "Biking",
     * "road_biking", "hiking", or Strava's GPX numbers (1 ride, 4 hike, 9 run).
     */
    fun fromFile(name: String?): Sport? {
        val n = name?.trim()?.lowercase() ?: return null
        return when {
            n == "9" -> Sport.RUN
            n == "1" -> Sport.RIDE
            n == "4" -> Sport.HIKE
            "run" in n -> Sport.RUN
            "cycl" in n || "bik" in n || "ride" in n || "biking" in n -> Sport.RIDE
            "hik" in n -> Sport.HIKE
            else -> null
        }
    }

    /** FIT `sport` values (FIT profile): running 1, cycling 2, hiking 17, e-biking 21. */
    fun fit(sport: Int?): Sport? = when (sport) {
        1 -> Sport.RUN
        2, 21 -> Sport.RIDE
        17 -> Sport.HIKE
        else -> null
    }

    /** A readable name for the FIT sports RCH skips, for the report. */
    fun fitName(sport: Int?): String? = when (sport) {
        null -> null
        0 -> "Generic"
        4 -> "Fitness equipment"
        5 -> "Swimming"
        10 -> "Training"
        11 -> "Walking"
        12 -> "Cross-country skiing"
        13 -> "Alpine skiing"
        15 -> "Rowing"
        16 -> "Mountaineering"
        19 -> "Paddling"
        else -> "FIT sport $sport"
    }
}
