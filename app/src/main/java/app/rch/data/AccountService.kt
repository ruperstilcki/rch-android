package app.rch.data

import android.content.Context
import app.rch.data.local.LocalDatabases
import app.rch.importer.ImportJobs
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Sign-out and account deletion, which touch both the session and the user's data. */
class AccountService(
    private val auth: AuthRepository,
    private val profile: ProfileRepository,
    private val databases: LocalDatabases,
    private val imports: ImportJobs,
) {

    /**
     * Signs out and removes this account's data from the phone (SPEC §4.4). The caller first checks
     * with [ActivityRepository.sendBeforeSignOut] that everything reached the server.
     */
    suspend fun signOut(context: Context) {
        withTimeoutOrNull(FLUSH_MS) { profile.flushPendingWrites() }
        val uid = auth.userId
        auth.signOut(context)
        imports.forget()
        profile.clearLocalData()
        uid?.let(databases::delete)
    }

    /**
     * Confirms the Google account, deletes all of the user's data on the server, then the user
     * (SPEC §11). Returns false if the user closed the account picker.
     */
    suspend fun deleteAccount(activityContext: Context): Boolean {
        if (!auth.reauthenticate(activityContext)) return false
        val uid = auth.userId ?: return false
        withTimeout(DELETE_MS) { profile.deleteUserData(uid) }
        auth.deleteUser(activityContext)
        imports.forget()
        profile.clearLocalData()
        databases.delete(uid)
        return true
    }

    private companion object {
        const val FLUSH_MS = 3_000L
        const val DELETE_MS = 60_000L
    }
}
