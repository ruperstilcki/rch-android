package app.rch

import android.app.Application
import app.rch.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container; one instance per process, owned by [RchApp] (SPEC §4.1).
 * Later phases add the Room database, the Supabase client and the repositories here.
 */
class AppContainer(val application: Application) {

    /** For work that must outlive a screen (sync, import). */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = Settings(application)
}
