package app.adhyayandesk.telegram

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

/** One message the bot sent, or tried to send. [auto] is true for the daily reminders and wishes; [text] is plain (no markup). */
data class SentItem(val at: Long, val key: String, val name: String, val kind: String, val note: String, val ok: Boolean, val why: String, val text: String, val auto: Boolean)

/**
 * Everything sent through the bot, newest first (the last 300), so it is clear what already went out and with what words.
 * Kept in a file on this phone only; it is not synced.
 */
object SentLog {
    private const val MAX = 300
    private var file: File? = null
    private val io = Executors.newSingleThreadExecutor()
    private val state = MutableStateFlow<List<SentItem>>(emptyList())
    val items: StateFlow<List<SentItem>> = state

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "sent_messages.jsonl")
        file = f
        state.value = runCatching { f.readLines().mapNotNull { runCatching { fromJson(JSONObject(it)) }.getOrNull() } }.getOrDefault(emptyList())
    }

    @Synchronized
    fun add(item: SentItem) {
        var list = state.value
        // a retry of the same failed message replaces the earlier failure instead of adding another line
        if (!item.ok) list = list.filterNot { !it.ok && it.key == item.key && it.kind == item.kind && it.auto == item.auto && day(it.at) == day(item.at) }
        list = (listOf(item) + list).take(MAX)
        state.value = list
        val f = file ?: return
        io.execute { runCatching { f.writeText(list.joinToString("\n") { toJson(it).toString() }) } }
    }

    fun record(key: String, name: String, kind: String, note: String, fail: TgFail?, text: String, auto: Boolean) =
        add(SentItem(System.currentTimeMillis(), key, name, kind, note, fail == null, fail?.words.orEmpty(), TelegramBot.plain(text), auto))

    fun day(at: Long): Long = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    fun isToday(at: Long) = day(at) == LocalDate.now().toEpochDay()
    fun timeOf(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)).lowercase()

    /** A reminder (fee, renewal, or a message typed by hand) already sent to this person today; birthdays and receipts do not count. */
    fun reminderToday(key: String): SentItem? =
        state.value.firstOrNull { it.ok && it.key == key && isToday(it.at) && it.kind != "Birthday" && it.kind != "Receipt" }

    private fun toJson(x: SentItem) = JSONObject().put("at", x.at).put("key", x.key).put("name", x.name).put("kind", x.kind).put("note", x.note)
        .put("ok", x.ok).put("why", x.why).put("text", x.text).put("auto", x.auto)
    private fun fromJson(o: JSONObject) = SentItem(o.getLong("at"), o.getString("key"), o.optString("name"), o.optString("kind"), o.optString("note"),
        o.getBoolean("ok"), o.optString("why"), o.optString("text"), o.optBoolean("auto"))
}
