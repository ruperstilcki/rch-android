package app.rch.share

import app.rch.domain.LatLon

/** Image sizes (SPEC §9): a story for Instagram and WhatsApp status, a square post. */
enum class ShareFormat(val width: Int, val height: Int) {
    STORY(1080, 1920),
    SQUARE(1080, 1080),
}

/** How an activity is drawn: on a map, only its line (a sticker for a photo), or only numbers. */
enum class ShareTemplate { MAP, ROUTE, NUMBERS }

/** One number under the big one: "5:12" over "PACE /KM". */
data class ShareStat(val value: String, val label: String)

/** What fills the middle of the image. */
sealed interface ShareVisual {
    /** A route already cut by the privacy zone; [trimmed] when the zone took something away. */
    data class Route(val route: List<List<LatLon>>, val trimmed: Boolean) : ShareVisual

    /** Distance per day, month or year: one value per sport ([colors]) in each bucket. */
    data class Bars(val buckets: List<DoubleArray>, val colors: IntArray, val labels: List<String>) : ShareVisual

    /** A medal: its short text ("5K") or an icon (a 24 × 24 Material icon path), in its color. */
    data class Badge(val text: String?, val icon: android.graphics.Path?, val color: Int) : ShareVisual

    data object None : ShareVisual
}

/**
 * Everything an image says, already in the app language. [date] goes in the top right corner,
 * [eyebrow] in the accent color over the big number, [subtitle] under it.
 */
data class ShareCard(
    val date: String,
    val eyebrow: String,
    val big: String,
    val unit: String,
    val stats: List<ShareStat>,
    val accent: Int,
    val visual: ShareVisual = ShareVisual.None,
    val subtitle: String? = null,
) {
    val hasRoute: Boolean get() = visual is ShareVisual.Route && visual.route.any { it.size >= 2 }
}
