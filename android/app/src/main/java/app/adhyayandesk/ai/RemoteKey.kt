package app.adhyayandesk.ai

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import app.adhyayandesk.AppSettings

/**
 * The Gemini and Groq keys set once by the owner in the Firebase console (Remote Config, parameters "gemini_key" and "groq_key").
 * Every phone gets them automatically, also after a reinstall, without signing in. A key typed in the app is never replaced.
 */
object RemoteKey {
    const val PARAM = "gemini_key"
    const val GROQ_PARAM = "groq_key"

    fun fetch(ctx: Context) {
        runCatching {
            if (FirebaseApp.getApps(ctx).isEmpty() && FirebaseApp.initializeApp(ctx) == null) return
            val rc = FirebaseRemoteConfig.getInstance()
            rc.setConfigSettingsAsync(FirebaseRemoteConfigSettings.Builder().setMinimumFetchIntervalInSeconds(3600).build())
            rc.fetchAndActivate().addOnCompleteListener {
                val k = rc.getString(PARAM).trim()
                // only fill the key when none is saved, or when the saved one also came from here: a key the owner typed is kept
                if (AiProvider.GEMINI.accepts(k) && k != AppSettings.geminiKey && (AppSettings.geminiKey.isBlank() || AppSettings.geminiFromFirebase)) {
                    AppSettings.geminiKey = k; AppSettings.geminiModel = ""; AppSettings.geminiFromFirebase = true
                }
                val g = rc.getString(GROQ_PARAM).trim()
                // same rule as Gemini: fill only when none is saved, or when the saved one also came from here
                if (g.startsWith("gsk_") && g != AppSettings.keyOf("GROQ") && (AppSettings.keyOf("GROQ").isBlank() || AppSettings.groqFromFirebase)) {
                    AppSettings.setKeyOf("GROQ", g); AppSettings.groqFromFirebase = true
                }
                if (!it.isSuccessful) Log.w("RemoteKey", "fetch failed", it.exception)
            }
        }.onFailure { Log.w("RemoteKey", "remote config", it) }
    }
}
