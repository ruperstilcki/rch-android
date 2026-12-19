package app.rch

import android.app.Application
import app.rch.data.AccountService
import app.rch.data.AuthRepository
import app.rch.data.Backend
import app.rch.data.ProfileRepository
import app.rch.data.Settings
import app.rch.data.ActivityRepository
import app.rch.data.RecordsRepository
import app.rch.data.local.LocalDatabases
import app.rch.importer.ImportInbox
import app.rch.importer.ImportJobs
import app.rch.tracking.Recorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container; one instance per process, owned by [RchApp] (SPEC §4.1).
 * The backend parts are created on first use, and only when [Backend.isConfigured]: without the
 * Firebase values the app shows "Server not set up" and never touches them.
 */
class AppContainer(val application: Application) {

    /** For work that must outlive a screen (sync, import, account deletion). */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = Settings(application)

    val auth by lazy { AuthRepository(BuildConfig.GOOGLE_WEB_CLIENT_ID) }
    val profile by lazy { ProfileRepository(auth, applicationScope) }
    val account by lazy { AccountService(auth, profile, databases, imports) }

    /** Room databases, one per signed-in user. */
    val databases = LocalDatabases(application)

    val activities by lazy { ActivityRepository(application, auth, databases, applicationScope) }

    /** Records and medals (SPEC §8), from the activities. */
    val records by lazy { RecordsRepository(application, auth, databases, activities, applicationScope) }

    /** Import (SPEC §10): files waiting for it, and the background job. */
    val importInbox by lazy { ImportInbox(application, applicationScope) }
    val imports by lazy { ImportJobs(application, auth) }

    val recorder by lazy {
        Recorder(
            app = application,
            scope = applicationScope,
            databases = databases,
            userId = { auth.userId },
            weightKg = { profile.profile.value?.weightKg },
            onSaved = { activities.saveRecorded(it) },
        )
    }
}
