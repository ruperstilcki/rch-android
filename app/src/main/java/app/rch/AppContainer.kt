package app.rch

import android.app.Application
import app.rch.data.AccountService
import app.rch.data.AuthRepository
import app.rch.data.Backend
import app.rch.data.ProfileRepository
import app.rch.data.Settings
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
    val account by lazy { AccountService(auth, profile) }
}
