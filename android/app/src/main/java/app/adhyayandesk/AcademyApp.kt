package app.adhyayandesk

import android.app.Application
import androidx.work.Configuration
import app.adhyayandesk.notify.Reminders

class AcademyApp : Application(), Configuration.Provider {
    // WorkManager (daily reminders) is set up here explicitly so it never depends on automatic start-up.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)
        runCatching { app.adhyayandesk.cloud.Cloud.start(this) } // cloud sync must never stop the app opening
        runCatching { Reminders.createChannel(this) }
        runCatching { Reminders.schedule(this) } // a reminder problem must never stop the app opening
        runCatching { app.adhyayandesk.ai.News.load(this); app.adhyayandesk.ai.News.schedule(this) }
        app.adhyayandesk.ai.RemoteKey.fetch(this) // the Gemini key set in the Firebase console
        app.adhyayandesk.telegram.TelegramBot.app = this
        runCatching { app.adhyayandesk.telegram.SentLog.init(this) }
        runCatching { app.adhyayandesk.telegram.BotWorker.schedule(this) }
    }
}
