package app.adhyayandesk.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import kotlinx.coroutines.flow.first
import app.adhyayandesk.AppSettings
import app.adhyayandesk.MainActivity
import app.adhyayandesk.R
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.telegram.TgFail
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

object Reminders {
    private const val CH = "daily"

    fun createChannel(ctx: Context) {
        val ch = NotificationChannel(CH, "Daily reminders", NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = "Enquiry follow-ups, fees due and library renewals"
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    /** Schedules one check every day at the time chosen in Settings. */
    fun cancel(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork("daily") }

    private fun needsNetwork(): Constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(ctx: Context) {
        if (!AppSettings.dailyOn) { cancel(ctx); return }
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(AppSettings.reminderHour, AppSettings.reminderMinute)
        if (!next.isAfter(now)) {
            next = next.plusDays(1)
            // The time passed today and today's run never finished (the phone was off): run it once now.
            if (!AppSettings.remindedOn("done", now.toLocalDate().toEpochDay())) {
                WorkManager.getInstance(ctx).enqueueUniqueWork("daily-catchup", ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<DailyWorker>().setConstraints(needsNetwork()).build())
            }
        }
        val delay = Duration.between(now, next).toMinutes()
        val req = PeriodicWorkRequestBuilder<DailyWorker>(24, TimeUnit.HOURS)
            .setConstraints(needsNetwork())
            .setInitialDelay(delay, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun notify(ctx: Context, text: String, id: Int = 1, title: String = AppSettings.academyName) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_notify).setContentTitle(title)
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}

class DailyWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val db = AppDb.get(applicationContext)
        val today = LocalDate.now().toEpochDay()
        val enq = db.enquiries().dueCount(today)
        val all = app.adhyayandesk.students.studentsWithFeesNow(db.students()).filter { it.current }
        val fees = all.count { it.nextDue != null && it.nextDue <= today }
        val now = LocalDate.now()
        val bdays = all.count { app.adhyayandesk.home.isBirthday(it.dob, now) } +
            db.library().allMembers().count { it.active && app.adhyayandesk.home.isBirthday(it.dob, now) }
        val lib = db.library().expiringCount(today + 3)
        val parts = buildList {
            if (enq > 0) add("$enq enquiry follow-up(s)")
            if (fees > 0) add("$fees student(s) with fees due")
            if (lib > 0) add("$lib library renewal(s)")
            if (bdays > 0) add("$bdays birthday(s) 🎂")
        }
        // the phone notice is shown once a day, even when this run is a retry
        if (parts.isNotEmpty() && AppSettings.dailyOn && !AppSettings.remindedOn("notice", today)) {
            Reminders.notify(applicationContext, "Today: " + parts.joinToString(", "))
            AppSettings.markReminded("notice", today)
        }
        val failed = telegram(db, all, today, now)
        // a retry sends only what has not gone yet today; after three tries the day is closed
        if (failed > 0 && runAttemptCount < 3) return Result.retry()
        AppSettings.markReminded("done", today)
        return Result.success()
    }

    /**
     * The bot's daily work: due reminders (2 days before and on the day), birthday wishes, the staff digest.
     * Each message is recorded for the day when it goes, so a retry never sends it twice.
     * Returns how many failed for a reason that may pass on a retry.
     */
    private suspend fun telegram(db: AppDb, all: List<app.adhyayandesk.data.StudentWithFees>, today: Long, now: LocalDate): Int {
        val bot = app.adhyayandesk.telegram.TelegramBot
        if (!bot.connected) return 0
        bot.refresh()
        val rupees = { v: Long -> app.adhyayandesk.students.rupees(v) }
        var retry = 0
        fun record(name: String, fail: TgFail?) {
            when (fail) {
                null -> AppSettings.markReminded(name, today)
                TgFail.BUSY, TgFail.TIMEOUT, TgFail.OFFLINE, TgFail.OTHER -> retry++
                else -> Unit
            }
        }
        suspend fun once(name: String, key: String, text: String, who: String, kind: String, note: String) {
            if (AppSettings.remindedOn(name, today)) return
            val fail = bot.sendKeyOutcome(key, text)
            app.adhyayandesk.telegram.SentLog.record(key, who, kind, note, fail, text, true) // shown in Sent messages
            record(name, fail)
        }
        // the automatic birthday wish: in Marathi or in English, as chosen in Settings (never both)
        fun wish(name: String) = if (AppSettings.tgBirthdayLang == "en") bot.esc(app.adhyayandesk.Templates.fill("birthday", false, mapOf("name" to name.substringBefore(' '))))
            else bot.esc(app.adhyayandesk.home.birthdayWish(name))
        if (AppSettings.tgDue) {
            all.filter { bot.isLinked("s${it.id}") && it.nextDue != null && (it.nextDue == today || it.nextDue == today + 2) }.forEach {
                once("tgdue_s${it.id}", "s${it.id}", app.adhyayandesk.Templates.bot("fee", mapOf("name" to it.name.substringBefore(' '), "course" to it.course,
                    "amount" to rupees(it.nextDueAmount), "date" to app.adhyayandesk.students.shortDate(it.nextDue!!))),
                    it.name, "Fee reminder", if (it.nextDue == today) "on the day" else "2 days before")
            }
            if (AppSettings.tgMembers) db.library().allMembers().filter { it.active && (it.validTill == today || it.validTill == today + 2) }.forEach { m ->
                val key = app.adhyayandesk.library.telegramKeyOf(m).orEmpty() // own link, or the link of the student they are
                if (key.isNotBlank()) once("tglib_$key", key, app.adhyayandesk.Templates.bot("library", mapOf("name" to m.name.substringBefore(' '),
                    "seat" to "${m.seatNo}" + (if (m.hasLocker) " + locker" else ""), "date" to app.adhyayandesk.students.shortDate(m.validTill), "amount" to rupees(m.monthlyFee))),
                    m.name, "Renewal", if (m.validTill == today) "on the day" else "2 days before")
            }
        }
        if (AppSettings.tgBirthday) all.filter { bot.isLinked("s${it.id}") && app.adhyayandesk.home.isBirthday(it.dob, now) }.forEach {
            once("tgbday_s${it.id}", "s${it.id}", wish(it.name), it.name, "Birthday", "today")
        }
        // Abhyasika members who are not students (a member who is a student gets the student's wish above)
        if (AppSettings.tgBirthday && AppSettings.tgMembers) db.library().allMembers().filter { it.active && it.studentId == null && app.adhyayandesk.home.isBirthday(it.dob, now) }.forEach { m ->
            val key = app.adhyayandesk.library.telegramKeyOf(m) ?: return@forEach
            once("tgbdaym_${m.id}", key, wish(m.name), m.name, "Birthday", "today")
        }
        if (AppSettings.tgEnquiry && AppSettings.botStaffChat != 0L) {
            val due = db.enquiries().all().first().filter { (it.status == "NEW" || it.status == "CONTACTED") && it.followUpOn <= today }
            if (due.isNotEmpty() && !AppSettings.remindedOn("tgdigest", today)) {
                val digest = "Enquiry follow-ups today (${due.size}):\n" +
                    due.joinToString("\n") { "• ${bot.esc(it.name)} (${it.mobile})" + if (it.course.isNotBlank()) " — ${bot.esc(it.course)}" else "" }
                record("tgdigest", bot.sendOutcome(AppSettings.botStaffChat, digest))
            }
        }
        return retry
    }
}
