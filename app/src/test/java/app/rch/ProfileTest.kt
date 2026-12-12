package app.rch

import app.rch.data.PrivacyZone
import app.rch.data.Profile
import app.rch.data.WeightInput
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileTest {

    @Test
    fun weightAcceptsCommaAndDot() {
        assertEquals(WeightInput.Valid(72.5), WeightInput.parse("72,5"))
        assertEquals(WeightInput.Valid(72.5), WeightInput.parse(" 72.5 "))
        assertEquals(WeightInput.Valid(80.0), WeightInput.parse("80"))
        assertEquals(WeightInput.Valid(72.3), WeightInput.parse("72,34"))
    }

    @Test
    fun emptyWeightClearsIt() {
        assertEquals(WeightInput.Clear, WeightInput.parse(""))
        assertEquals(WeightInput.Clear, WeightInput.parse("   "))
    }

    @Test
    fun weightOutsideTheAllowedRangeIsRejected() {
        // Same limits as validProfile() in firebase/firestore.rules
        assertEquals(WeightInput.Invalid, WeightInput.parse("19.9"))
        assertEquals(WeightInput.Invalid, WeightInput.parse("300.1"))
        assertEquals(WeightInput.Invalid, WeightInput.parse("abc"))
        assertEquals(WeightInput.Valid(20.0), WeightInput.parse("20"))
        assertEquals(WeightInput.Valid(300.0), WeightInput.parse("300"))
    }

    @Test
    fun profileFromFirestoreFields() {
        // Firestore returns whole numbers as Long.
        val p = Profile.fromFields(mapOf("displayName" to "Ana", "weightKg" to 72L, "privacyZoneM" to 500L, "createdAt" to Any()))
        assertEquals(Profile("Ana", 72.0, 500), p)
        assertEquals(72.5, Profile.fromFields(mapOf("weightKg" to 72.5)).weightKg)
    }

    @Test
    fun missingOrUnknownValuesGetDefaults() {
        assertEquals(Profile("", null, PrivacyZone.DEFAULT), Profile.fromFields(emptyMap()))
        assertEquals(PrivacyZone.DEFAULT, Profile.fromFields(mapOf("privacyZoneM" to 333L)).privacyZoneM)
        assertEquals(null, Profile.fromFields(mapOf("weightKg" to null)).weightKg)
    }
}
