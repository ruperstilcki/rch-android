package app.rch.domain

/**
 * Ascent and descent from a noisy altitude series (SPEC §5): the altitude is smoothed with a moving
 * average, and a change only counts once it passes [thresholdM], so noise makes no fake climbing.
 */
class ElevationCounter(private val window: Int, private val thresholdM: Double = 3.0) {
    private val recent = ArrayDeque<Double>()
    private var sum = 0.0
    private var reference: Double? = null

    var ascentM = 0.0
        private set
    var descentM = 0.0
        private set
    var smoothed: Double? = null
        private set
    var min: Double? = null
        private set
    var max: Double? = null
        private set

    fun add(altitudeM: Double) {
        recent.addLast(altitudeM)
        sum += altitudeM
        if (recent.size > window) sum -= recent.removeFirst()
        val value = sum / recent.size
        smoothed = value
        min = min?.coerceAtMost(value) ?: value
        max = max?.coerceAtLeast(value) ?: value
        val ref = reference
        when {
            ref == null -> reference = value
            value - ref >= thresholdM -> {
                ascentM += value - ref
                reference = value
            }
            ref - value >= thresholdM -> {
                descentM += ref - value
                reference = value
            }
        }
    }
}

/**
 * Altitude for one recording. With a barometer, ascent comes from air pressure (precise changes) and
 * GPS only sets the level: the offset between the two is averaged over the whole activity. Without
 * one, GPS altitude is used directly, smoothed over a longer window because it is noisier.
 */
class AltitudeTracker(useBarometer: Boolean, samplesPerWindow: Int) {
    private val barometer = useBarometer
    private val counter = ElevationCounter(if (useBarometer) samplesPerWindow else samplesPerWindow * 2)
    private var offsetSum = 0.0
    private var offsetCount = 0

    fun add(gpsAltM: Double?, baroAltM: Double?) {
        if (barometer) {
            baroAltM ?: return
            if (gpsAltM != null) {
                offsetSum += gpsAltM - baroAltM
                offsetCount++
            }
            counter.add(baroAltM)
        } else {
            gpsAltM?.let(counter::add)
        }
    }

    private val offset: Double get() = if (offsetCount == 0) 0.0 else offsetSum / offsetCount

    val ascentM: Double get() = counter.ascentM
    val descentM: Double get() = counter.descentM
    val currentM: Double? get() = counter.smoothed?.plus(offset)
    val minM: Double? get() = counter.min?.plus(offset)
    val maxM: Double? get() = counter.max?.plus(offset)
}
