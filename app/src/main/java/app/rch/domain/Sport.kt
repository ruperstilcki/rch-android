package app.rch.domain

/** The three sports (SPEC §5). [key] is what the database and imports store. */
enum class Sport(val key: String) {
    RUN("run"),
    RIDE("ride"),
    HIKE("hike");

    companion object {
        fun fromKey(key: String): Sport? = entries.firstOrNull { it.key == key }
    }
}
