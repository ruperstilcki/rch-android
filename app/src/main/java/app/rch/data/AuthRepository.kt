package app.rch.data

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await

sealed interface Account {
    data object Loading : Account
    data object SignedOut : Account
    data class SignedIn(val userId: String, val email: String?, val name: String?) : Account
}

/** Google sign-in is not set up in this build (no Web client ID). */
class SignInNotConfiguredException : Exception("Google Web client ID is missing")

/**
 * Google sign-in (SPEC §4.4): Credential Manager gives a Google ID token, Firebase Auth turns it
 * into a session. The session stays on the phone, so the app works offline after the first sign-in.
 */
class AuthRepository(private val webClientId: String) {

    private val auth: FirebaseAuth get() = Firebase.auth

    val account: Flow<Account> = callbackFlow {
        // Called right away with the saved user, then on every sign-in and sign-out.
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser.toAccount()) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged()

    val userId: String? get() = auth.currentUser?.uid

    /**
     * Shows Google's account picker; [activityContext] must be an Activity. Returns false when the
     * user closed the picker.
     */
    suspend fun signInWithGoogle(activityContext: Context): Boolean {
        val token = googleIdToken(activityContext) ?: return false
        auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        return true
    }

    /** Firebase asks for a fresh sign-in before deleting an account. False if the user cancelled. */
    suspend fun reauthenticate(activityContext: Context): Boolean {
        val user = auth.currentUser ?: return false
        val token = googleIdToken(activityContext) ?: return false
        user.reauthenticate(GoogleAuthProvider.getCredential(token, null)).await()
        return true
    }

    suspend fun signOut(context: Context) {
        auth.signOut()
        forgetGoogleAccount(context)
    }

    /** Deletes the Firebase user; their data must be deleted before (AccountService). */
    suspend fun deleteUser(context: Context) {
        auth.currentUser?.delete()?.await()
        forgetGoogleAccount(context)
    }

    private suspend fun googleIdToken(activityContext: Context): String? {
        if (webClientId.isBlank()) throw SignInNotConfiguredException()
        val manager = CredentialManager.create(activityContext)
        val response: GetCredentialResponse = try {
            val option = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId)
                .build()
            manager.getCredential(activityContext, GetCredentialRequest.Builder().addCredentialOption(option).build())
        } catch (e: GetCredentialCancellationException) {
            return null
        } catch (e: NoCredentialException) {
            // No Google account offered in the bottom sheet: fall back to the full "Sign in with Google" flow.
            val option = GetSignInWithGoogleOption.Builder(webClientId).build()
            try {
                manager.getCredential(activityContext, GetCredentialRequest.Builder().addCredentialOption(option).build())
            } catch (e: GetCredentialCancellationException) {
                return null
            }
        }
        return GoogleIdTokenCredential.createFrom(response.credential.data).idToken
    }

    // Next sign-in shows the account picker again instead of silently picking the same account.
    private suspend fun forgetGoogleAccount(context: Context) {
        attempt { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    private fun FirebaseUser?.toAccount(): Account =
        if (this == null) Account.SignedOut else Account.SignedIn(uid, email, displayName)
}
