package app.adhyayandesk

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.adhyayandesk.enquiries.EnquiriesTab
import app.adhyayandesk.home.HomeTab
import app.adhyayandesk.library.LibraryTab
import app.adhyayandesk.lock.LockStore
import app.adhyayandesk.settings.SettingsTab
import app.adhyayandesk.students.StudentsTab
import app.adhyayandesk.ui.VidyadhanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = AcademyApp::class)
class TabsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(c: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent { VidyadhanTheme { c() } }
        rule.waitForIdle()
    }
    @Test fun home() = show { HomeTab { _, _ -> } }
    @Test fun money() = show { app.adhyayandesk.money.MoneyTab() }
    @Test fun students() = show { StudentsTab() }
    @Test fun enquiries() = show { EnquiriesTab() }
    @Test fun library() = show { LibraryTab() }
    @Test fun settings() = show { SettingsTab(LockStore(ApplicationProvider.getApplicationContext())) }
}
