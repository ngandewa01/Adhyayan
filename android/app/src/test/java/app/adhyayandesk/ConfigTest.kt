package app.adhyayandesk

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ConfigTest {
    /** Google sign-in needs the web client id from google-services.json built into the app. */
    @Test fun googleSignInClientIdIsBuiltIn() {
        assumeTrue("no google-services.json in this build (phone-only)", BuildConfig.WEB_CLIENT_ID.isNotEmpty())
        assertTrue("WEB_CLIENT_ID missing: '${BuildConfig.WEB_CLIENT_ID}'", BuildConfig.WEB_CLIENT_ID.endsWith(".apps.googleusercontent.com"))
    }
}
