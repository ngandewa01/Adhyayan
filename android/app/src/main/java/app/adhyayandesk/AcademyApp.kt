package app.adhyayandesk

import android.app.Application
import androidx.work.Configuration
import kotlinx.coroutines.launch
import app.adhyayandesk.notify.Reminders

class AcademyApp : Application(), Configuration.Provider {
    // WorkManager (daily reminders) is set up here explicitly so it never depends on automatic start-up.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // Sales-demo build: every cold start wipes whatever was entered and starts from the sample academy again.
        if (BuildConfig.DEMO) runCatching { app.adhyayandesk.demo.DemoData.wipe(this) }
        AppSettings.init(this)
        if (BuildConfig.DEMO) runCatching { kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { app.adhyayandesk.demo.DemoData.seedOnce(this@AcademyApp) } }
        runCatching { app.adhyayandesk.cloud.Cloud.start(this) } // cloud sync must never stop the app opening
        runCatching { Reminders.createChannel(this) }
        runCatching { Reminders.schedule(this) } // a reminder problem must never stop the app opening
        runCatching { app.adhyayandesk.ai.News.load(this); app.adhyayandesk.ai.News.schedule(this) }
        app.adhyayandesk.telegram.TelegramBot.app = this
        runCatching { app.adhyayandesk.telegram.SentLog.init(this) }
        runCatching { app.adhyayandesk.telegram.BotWorker.schedule(this) }
    }
}
