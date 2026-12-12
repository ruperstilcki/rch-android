package app.rch.data

import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.tasks.await

/** `users/{uid}`: settings that follow the account to a new phone (SPEC §11). */
data class Profile(
    val displayName: String = "",
    val weightKg: Double? = null,
    val privacyZoneM: Int = PrivacyZone.DEFAULT,
) {
    companion object {
        const val NAME = "displayName"
        const val WEIGHT = "weightKg"
        const val PRIVACY_ZONE = "privacyZoneM"
        const val CREATED = "createdAt"
        const val UPDATED = "updatedAt"

        /** From a Firestore document; numbers may come back as Long or Double. */
        fun fromFields(fields: Map<String, Any?>): Profile = Profile(
            displayName = fields[NAME] as? String ?: "",
            weightKg = (fields[WEIGHT] as? Number)?.toDouble(),
            privacyZoneM = (fields[PRIVACY_ZONE] as? Number)?.toInt()?.takeIf { it in PrivacyZone.choices }
                ?: PrivacyZone.DEFAULT,
        )
    }
}

/** Radius around the start and end of a shared route that is hidden (SPEC §9). */
object PrivacyZone {
    const val DEFAULT = 200
    val choices = listOf(0, 200, 500, 1000)
}

/** The weight field: empty clears it, otherwise 20–300 kg with a comma or a dot. */
sealed interface WeightInput {
    data object Clear : WeightInput
    data class Valid(val kg: Double) : WeightInput
    data object Invalid : WeightInput

    companion object {
        fun parse(text: String): WeightInput {
            val t = text.trim().replace(',', '.')
            if (t.isEmpty()) return Clear
            val kg = t.toDoubleOrNull() ?: return Invalid
            if (kg < 20 || kg > 300) return Invalid
            return Valid(Math.round(kg * 10) / 10.0)
        }
    }
}

/**
 * The signed-in user's data in Firestore. Firestore keeps its own copy on the phone, so the
 * profile is there offline and changes made offline are sent when the internet is back.
 */
class ProfileRepository(private val auth: AuthRepository, scope: CoroutineScope) {

    // Not cached: after clearLocalData() Firestore hands out a fresh instance.
    private val db: FirebaseFirestore get() = Firebase.firestore

    private fun userDoc(uid: String): DocumentReference = db.collection(USERS).document(uid)

    @OptIn(ExperimentalCoroutinesApi::class)
    val profile: StateFlow<Profile?> = auth.account
        .map { (it as? Account.SignedIn)?.userId }
        .distinctUntilChanged()
        .flatMapLatest { uid ->
            if (uid == null) {
                flowOf(null)
            } else {
                userDoc(uid).snapshots()
                    .map { snap -> snap.data?.let(Profile::fromFields) }
                    .catch { emit(null) }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * First sign-in: creates the profile with the Google name. A transaction reads from the server,
     * so an empty offline cache can never overwrite a profile that exists.
     */
    suspend fun ensureExists(uid: String, googleName: String?) {
        val ref = userDoc(uid)
        db.runTransaction { tx ->
            if (!tx.get(ref).exists()) {
                tx.set(
                    ref,
                    mapOf(
                        Profile.NAME to googleName.orEmpty().take(80),
                        Profile.PRIVACY_ZONE to PrivacyZone.DEFAULT,
                        Profile.CREATED to FieldValue.serverTimestamp(),
                        Profile.UPDATED to FieldValue.serverTimestamp(),
                    ),
                )
            }
        }.await()
    }

    // Changes apply on the phone at once and reach the server when it is reachable.
    fun setWeight(kg: Double?) = update(Profile.WEIGHT to kg)

    fun setPrivacyZone(meters: Int) = update(Profile.PRIVACY_ZONE to meters)

    private fun update(change: Pair<String, Any?>) {
        val uid = auth.userId ?: return
        userDoc(uid).update(mapOf(change, Profile.UPDATED to FieldValue.serverTimestamp()))
    }

    /** Everything under `users/{uid}`, then the profile itself. Needs the internet. */
    suspend fun deleteUserData(uid: String) {
        for (name in USER_COLLECTIONS) {
            val collection = userDoc(uid).collection(name)
            while (true) {
                val page = collection.limit(PAGE).get().await()
                if (page.isEmpty) break
                db.batch().apply { page.documents.forEach { delete(it.reference) } }.commit().await()
            }
        }
        userDoc(uid).delete().await()
    }

    /** Waits a little for changes made offline, so a quick sign-out does not lose them. */
    suspend fun flushPendingWrites() {
        attempt { db.waitForPendingWrites().await() }
    }

    /** On sign-out: nothing of this account stays on the phone (SPEC §4.4). */
    suspend fun clearLocalData() {
        attempt {
            val instance = db
            instance.terminate().await()
            instance.clearPersistence().await()
        }
    }

    private companion object {
        const val USERS = "users"

        /** Collections under users/{uid}, deleted with the account. Phase 3 adds activities and tracks. */
        val USER_COLLECTIONS = emptyList<String>()
        const val PAGE = 400L
    }
}
