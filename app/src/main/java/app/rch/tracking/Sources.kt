package app.rch.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.altitude.AltitudeConverterCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

object Permissions {
    fun hasPreciseLocation(context: Context) = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasActivityRecognition(context: Context) =
        Build.VERSION.SDK_INT < 29 || granted(context, Manifest.permission.ACTIVITY_RECOGNITION)

    fun hasNotifications(context: Context) =
        Build.VERSION.SDK_INT < 33 || granted(context, Manifest.permission.POST_NOTIFICATIONS)

    /** What the recording asks for at once, after the explanation (SPEC §5.1); steps only where counted. */
    fun forRecording(countSteps: Boolean): Array<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        if (countSteps && Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACTIVITY_RECOGNITION)
    }.toTypedArray()

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

/** GPS fixes from the fused location provider, as long as the flow is collected. */
class LocationSource(private val context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission") // checked first; a later revocation ends the flow
    fun updates(intervalMs: Long): Flow<Location> = callbackFlow {
        if (!Permissions.hasPreciseLocation(context)) {
            close()
            return@callbackFlow
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs)
            .setWaitForAccurateLocation(false)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { trySend(it) }
            }
        }
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            close(e)
            return@callbackFlow
        }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    /** The phone's last known position, only to center the map until the first fix of the recording. */
    @SuppressLint("MissingPermission") // checked first
    fun lastKnown(onResult: (Location) -> Unit) {
        if (!Permissions.hasPreciseLocation(context)) return
        try {
            client.lastLocation.addOnSuccessListener { it?.let(onResult) }
        } catch (_: SecurityException) {
            // permission taken away in the meantime: the map waits for the first fix
        }
    }

    /** GPS quality while collected, checked every second (the start screen's GPS status). */
    fun signal(intervalMs: Long): Flow<GpsSignal> = channelFlow {
        var lastFix = 0L
        var accuracy = Float.MAX_VALUE
        launch {
            updates(intervalMs).collect {
                if (it.isFresh()) {
                    lastFix = SystemClock.elapsedRealtime()
                    accuracy = if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE
                }
            }
        }
        while (true) {
            send(gpsSignal(lastFix, accuracy, intervalMs))
            delay(1_000)
        }
    }.distinctUntilChanged()

    /**
     * Altitude above sea level. GPS gives height above the ellipsoid (about 45 m higher in Serbia),
     * so it is converted; if that fails, the raw height is used. Blocks: not on the main thread.
     */
    fun seaLevelAltitude(location: Location): Double? {
        if (!location.hasAltitude()) return null
        if (!LocationCompat.hasMslAltitude(location)) {
            try {
                AltitudeConverterCompat.addMslAltitudeToLocation(context, location)
            } catch (_: Exception) {
                return location.altitude
            }
        }
        return if (LocationCompat.hasMslAltitude(location)) LocationCompat.getMslAltitudeMeters(location) else location.altitude
    }
}

enum class GpsSignal { SEARCHING, WEAK, GOOD }

/** Searching until a fix arrives and again when fixes stop coming; weak when they are inaccurate. */
fun gpsSignal(lastFixElapsed: Long, accuracyM: Float, intervalMs: Long): GpsSignal {
    val age = SystemClock.elapsedRealtime() - lastFixElapsed
    return when {
        lastFixElapsed == 0L || age > intervalMs * 5 + 5_000 -> GpsSignal.SEARCHING
        accuracyM > GOOD_ACCURACY_M -> GpsSignal.WEAK
        else -> GpsSignal.GOOD
    }
}

/** The provider may hand over an old cached fix first; it says nothing about the signal now. */
fun Location.isFresh(): Boolean =
    SystemClock.elapsedRealtime() - LocationCompat.getElapsedRealtimeMillis(this) <= STALE_FIX_MS

private const val GOOD_ACCURACY_M = 15f
private const val STALE_FIX_MS = 10_000L

/**
 * Step counter and barometer while recording. Both keep their latest value for the next GPS fix;
 * the step counter counts from boot, so the recording subtracts its first value.
 */
class SensorSource(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val appContext = context.applicationContext
    private val pressure: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val stepCounter: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    val hasBarometer: Boolean get() = pressure != null

    /** Altitude from air pressure (standard atmosphere): right in its changes, not in its level. */
    @Volatile var barometricAltitude: Double? = null
        private set

    @Volatile var stepsSinceBoot: Int? = null
        private set

    fun start(countSteps: Boolean) {
        val m = manager ?: return
        pressure?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US) }
        if (countSteps && Permissions.hasActivityRecognition(appContext)) {
            stepCounter?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US) }
        }
    }

    fun stop() {
        manager?.unregisterListener(this)
        barometricAltitude = null
        stepsSinceBoot = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_PRESSURE ->
                barometricAltitude = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, event.values[0]).toDouble()
            Sensor.TYPE_STEP_COUNTER -> stepsSinceBoot = event.values[0].toInt()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        /** Lets the sensors batch readings for a few seconds, so they don't wake the phone each time. */
        const val BATCH_US = 5_000_000
    }
}
