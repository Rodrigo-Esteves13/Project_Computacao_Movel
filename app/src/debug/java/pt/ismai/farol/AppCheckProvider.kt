package pt.ismai.farol

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds only (this file is not in the release APK). The library prints a debug secret to
 * logcat; it is registered by hand in the Firebase console (Manage debug tokens) and never kept in the code or in Git.
 */
internal fun appCheckProviderFactory(): AppCheckProviderFactory = DebugAppCheckProviderFactory.getInstance()
