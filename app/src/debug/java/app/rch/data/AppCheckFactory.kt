package app.rch.data

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds use a debug token: on first start it is printed in logcat ("DebugAppCheckProvider")
 * and has to be added in Firebase → App Check → Apps → Manage debug tokens before enforcement.
 */
internal fun appCheckFactory(): AppCheckProviderFactory = DebugAppCheckProviderFactory.getInstance()
