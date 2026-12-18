package app.rch.data

import android.content.Context
import androidx.annotation.StringRes
import app.rch.BuildConfig
import app.rch.R
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Firebase from local.properties / CI values (SPEC §4.3) instead of google-services.json, so a
 * build without them still starts and shows "server not set up".
 */
object Backend {
    val isConfigured: Boolean = BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() &&
        BuildConfig.FIREBASE_APP_ID.isNotBlank() &&
        BuildConfig.FIREBASE_API_KEY.isNotBlank()

    /** Once, from RchApp.onCreate, before anything touches Firebase. */
    fun init(context: Context) {
        if (!isConfigured || FirebaseApp.getApps(context).isNotEmpty()) return
        val app = FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .build(),
        )
        // App Check proves requests come from this app (Play Integrity) or a registered debug build.
        // Firestore and Auth only refuse requests without it once enforcement is on in the console.
        FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory(appCheckFactory())
    }
}

/** Like runCatching, but never swallows coroutine cancellation. */
inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

fun Throwable.isNetwork(): Boolean =
    this is IOException ||
        this is FirebaseNetworkException ||
        (this is FirebaseFirestoreException && code == FirebaseFirestoreException.Code.UNAVAILABLE) ||
        this is kotlinx.coroutines.TimeoutCancellationException

/** The message to show for a failed server call. */
@StringRes
fun Throwable.messageRes(): Int = if (isNetwork()) R.string.error_network else R.string.error_generic
