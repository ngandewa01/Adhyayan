package app.adhyayandesk.telegram

import android.content.Context
import app.adhyayandesk.AppSettings
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.students.asDate
import app.adhyayandesk.students.rupees
import app.adhyayandesk.students.studentsWithFeesNow
import app.adhyayandesk.students.today
import app.adhyayandesk.ui.Contact
import app.adhyayandesk.ui.ReceiptData
import app.adhyayandesk.ui.receiptPdf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Telegram refused a call: [code] is Telegram's error_code (403 blocked, 429 busy, 400 chat not found). */
class TgApiException(val code: Int, message: String) : Exception(message)

/** Why a Telegram message did not go, in plain words for the owner. */
enum class TgFail(val words: String) {
    NOT_CONNECTED("The Telegram bot is not connected."),
    NOT_LINKED("This person has not tapped their Telegram link yet."),
    BLOCKED("They have blocked the bot on Telegram."),
    BUSY("Telegram is busy right now. Try again in a minute."),
    TIMEOUT("Telegram did not answer in time. Check the internet and try again."),
    OFFLINE("No internet connection."),
    OTHER("Telegram did not accept the message."),
}

/**
 * The academy's own Telegram bot (made by the owner with @BotFather), used straight from the phone through Telegram's Bot API.
 * Students press Start in the bot once; the app learns their chat from their @username and can then message them.
 */
object TelegramBot {

    /**
     * A message waiting for the owner's OK (the receipt after a payment, the confirmation after an admission). The app shows
     * it with its text; [send] runs only when Send is pressed. [editable] is false for receipts, whose text carries markup.
     */
    class Draft(val title: String, val to: String, val preview: String, val note: String, val editable: Boolean, val send: (String) -> Unit)
    private val waiting = kotlinx.coroutines.flow.MutableStateFlow<Draft?>(null)
    val draft: kotlinx.coroutines.flow.StateFlow<Draft?> = waiting
    fun propose(d: Draft) { waiting.value = d }
    fun clearDraft() { waiting.value = null }
    /** The receipt markup (bold tags) as plain text, for showing it before it is sent. */
    fun plain(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val connected: Boolean get() = AppSettings.botToken.isNotBlank() && AppSettings.botName.isNotBlank()
    /** Set by the app at start, so the bot can look people up by mobile number. */
    @Volatile var app: Context? = null
    val link: String get() = "https://t.me/${AppSettings.botName}"

    private fun call(method: String, form: Map<String, String> = emptyMap(), file: java.io.File? = null): JsonObject {
        val body = if (file == null) FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        else okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM).apply {
            form.forEach { (k, v) -> addFormDataPart(k, v) }
            addFormDataPart("document", file.name, file.asRequestBody("application/pdf".toMediaType()))
        }.build()
        val req = Request.Builder().url("https://api.telegram.org/bot${AppSettings.botToken}/$method").post(body).build()
        client.newCall(req).execute().use { r ->
            val o = Json.parseToJsonElement(r.body.string()).jsonObject
            if (o["ok"]?.jsonPrimitive?.booleanOrNull != true) throw TgApiException(
                o["error_code"]?.jsonPrimitive?.intOrNull ?: r.code,
                o["description"]?.jsonPrimitive?.contentOrNull ?: "Telegram said no (${r.code})")
            return o
        }
    }

    /** Checks the token and remembers the bot's username. */
    suspend fun connect(token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            AppSettings.botToken = token
            val name = call("getMe")["result"]!!.jsonObject["username"]!!.jsonPrimitive.content
            AppSettings.botName = name
            name
        }.onFailure { AppSettings.botName = "" }
    }

    fun disconnect() { AppSettings.botToken = ""; AppSettings.botName = "" }

    /** One poll at a time: several screens and the background worker can ask for updates at once. */
    private val pollLock = Mutex()

    /**
     * Reads new messages sent to the bot: who pressed Start (by @username), "/owner" from the owner, "/staff" in the staff group.
     * Returns how many students are linked.
     */
    suspend fun refresh(): Int = withContext(Dispatchers.IO) {
        if (!connected) return@withContext 0
        pollLock.withLock {
            runCatching {
                val res = call("getUpdates", mapOf("offset" to "${AppSettings.botOffset}", "timeout" to "0"))["result"]!!.jsonArray
                res.forEach { u ->
                    val o = u.jsonObject
                    val updateId = o["update_id"]!!.jsonPrimitive.long
                    // one bad update must not stop the rest; it is skipped and the offset moves on
                    runCatching {
                        val msg = o["message"]?.jsonObject
                        if (msg != null) {
                            val chat = msg["chat"]!!.jsonObject
                            val chatId = chat["id"]!!.jsonPrimitive.long
                            val type = chat["type"]?.jsonPrimitive?.contentOrNull ?: "private"
                            val text = msg["text"]?.jsonPrimitive?.contentOrNull ?: ""
                            val user = msg["from"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull
                            val fromId = msg["from"]?.jsonObject?.get("id")?.jsonPrimitive?.longOrNull
                            val contact = msg["contact"]?.jsonObject
                            val ownerId = AppSettings.botOwnerChat
                            when {
                                contact != null && type == "private" -> linkByPhone(chatId, fromId, contact)
                                text.startsWith("/start ") && type == "private" && text.removePrefix("/start ").trim() != "join" -> {
                                    AppSettings.setTelegramChat("k_" + text.removePrefix("/start ").trim(), chatId)
                                    reply(chatId, "✅ Connected to <b>${esc(AppSettings.academyName)}</b>. Your fee receipts and reminders will come here." + welcomeLinks())
                                    sendWelcomeFiles(chatId)
                                }
                                (text.trim() == "/start" || text.trim() == "/start join") && type == "private" -> askPhone(chatId)
                                // the owner is set in the app's Settings: "/owner CODE" in a private chat claims it with the one-time code.
                                // staff and students commands are accepted only from the owner's own Telegram account.
                                text.startsWith("/owner") && type == "private" && ownerCodeMatches(text) -> {
                                    AppSettings.botOwnerChat = chatId
                                    AppSettings.botOwnerCode = ""
                                    reply(chatId, "✅ You are now the owner. You will get test messages and the daily summary here.")
                                }
                                text.startsWith("/staff") && type != "private" && ownerId != 0L && fromId == ownerId -> AppSettings.botStaffChat = chatId
                                text.startsWith("/students") && type != "private" && ownerId != 0L && fromId == ownerId -> AppSettings.botStudentsChat = chatId
                                type == "private" && user != null -> AppSettings.setTelegramChat(user, chatId)
                            }
                        }
                    }
                    AppSettings.botOffset = updateId + 1
                }
            }
        }
        linkedCount()
    }

    /** True when the text is "/owner" followed by the one-time code the app is showing in Settings. */
    private fun ownerCodeMatches(text: String): Boolean {
        val code = AppSettings.botOwnerCode
        return code.isNotBlank() && text.trim().removePrefix("/owner").trim() == code
    }

    private fun reply(chat: Long, text: String, markup: String? = null) {
        runCatching { call("sendMessage", buildMap { put("chat_id", "$chat"); put("text", text); put("parse_mode", "HTML"); if (markup != null) put("reply_markup", markup) }) }
    }

    /** Someone opened the common bot link: ask them to share their phone number (a Telegram button). */
    private fun askPhone(chat: Long) = reply(chat,
        "Namaskar 🙏 Welcome to <b>${esc(AppSettings.academyName)}</b>.\nTo get your fee receipts and reminders here, tap <b>📱 Share my phone number</b> below.",
        """{"keyboard":[[{"text":"📱 Share my phone number","request_contact":true}]],"one_time_keyboard":true,"resize_keyboard":true}""")

    /** A shared phone number: connect every student, Abhyasika member and open enquiry with that mobile. */
    private suspend fun linkByPhone(chat: Long, fromId: Long?, contact: JsonObject) {
        val done = """{"remove_keyboard":true}"""
        val owner = contact["user_id"]?.jsonPrimitive?.longOrNull
        if (owner == null || owner != fromId) { reply(chat, "Please share <b>your own</b> number with the button.", done); return }
        val mobile = contact["phone_number"]?.jsonPrimitive?.contentOrNull.orEmpty().filter(Char::isDigit).takeLast(10)
        val ctx = app ?: return
        val db = AppDb.get(ctx)
        val names = mutableListOf<String>()
        db.students().allStudents().filter { it.mobile.takeLast(10) == mobile && mobile.length == 10 }.forEach { AppSettings.setTelegramChat("k_s${it.id}", chat); names += it.name }
        db.library().allMembers().filter { it.active && it.mobile.takeLast(10) == mobile && mobile.length == 10 }.forEach { AppSettings.setTelegramChat("k_m${it.id}", chat); names += it.name }
        db.enquiries().all().first().filter { it.mobile.takeLast(10) == mobile && mobile.length == 10 && it.status in listOf("NEW", "CONTACTED") }
            .forEach { AppSettings.setTelegramChat("k_e${it.id}", chat); names += it.name }
        if (names.isEmpty()) reply(chat, "We could not find +91 $mobile in ${esc(AppSettings.academyName)} records. Please ask the office to add or correct your mobile number, then tap /start again.", done)
        else reply(chat, "✅ Connected: <b>${esc(names.distinct().joinToString(", "))}</b>.\nYour fee receipts, reminders and academy updates will come here." + welcomeLinks(), done).also { sendWelcomeFiles(chat) }
    }

    /** The group link and syllabus, if the owner has added them in Settings. Sent once a student has started the bot. */
    fun welcomeLinks(): String {
        val parts = listOfNotNull(
            AppSettings.groupLink.takeIf { it.isNotBlank() }?.let { "👥 Academy group: ${esc(it)}" })
        return if (parts.isEmpty()) "" else "\n\n" + parts.joinToString("\n")
    }

    /** The new-student PDFs, sent after the welcome text. In the background, so the bot keeps answering. */
    fun sendWelcomeFiles(chat: Long) {
        val ctx = app ?: return
        val files = WelcomeFiles.present(ctx)
        if (files.isEmpty()) return
        scope.launch {
            for ((file, caption) in files) { sendDocument(chat, file, esc(caption)); kotlinx.coroutines.delay(1200) }
        }
    }

    /** Sends the current PDFs to everyone already connected. Returns (people who got them, people connected). */
    suspend fun sendFilesToAll(): Pair<Int, Int> {
        val ctx = app ?: return 0 to 0
        val files = WelcomeFiles.present(ctx)
        val chats = AppSettings.telegramChats().filterKeys { it.startsWith("k_") }.values.distinct()
        if (files.isEmpty()) return 0 to chats.size
        var sent = 0
        for (chat in chats) {
            if (files.all { (file, caption) -> sendDocument(chat, file, esc(caption)) }) sent++
            kotlinx.coroutines.delay(1200)
        }
        return sent to chats.size
    }

    /** The one link for everyone: students press Start and share their phone number to be connected. */
    val joinLink: String get() = "$link?start=join"

    fun linkedCount() = AppSettings.telegramChats().keys.count { it.startsWith("k_") }
    fun isLinked(key: String) = AppSettings.telegramChat("k_$key") != null
    /** Keys of everyone connected: s12 (student), m3 (Abhyasika member), e5 (enquiry). */
    fun linkedKeys(): List<String> = AppSettings.telegramChats().keys.filter { it.startsWith("k_") }.map { it.removePrefix("k_") }
    /** Stops messages to one person; they can connect again with the join link. */
    fun unlink(key: String) = AppSettings.clearTelegramChat("k_$key")
    /** The personal link for a student (s12), Abhyasika member (m3) or enquiry (e5): tapping Start in it links them. */
    fun linkFor(key: String) = "$link?start=$key"
    fun invite(key: String) = "${AppSettings.academyName}: get your fee receipts and reminders on Telegram. Tap ${linkFor(key)} and press Start."
    /** Sends to a person by their key; false if they have not tapped their link yet. */
    suspend fun sendToKey(key: String, text: String): Boolean = sendKeyOutcome(key, text) == null
    /** Like [sendToKey], and the result goes in the sent log (see [SentLog]), so it shows what was sent and when. */
    suspend fun sendLogged(key: String, text: String, kind: String = "Message", name: String = "", note: String = "", auto: Boolean = false): Boolean {
        val fail = sendKeyOutcome(key, text)
        SentLog.record(key, name, kind, note, fail, text, auto)
        return fail == null
    }
    /** Like [sendToKey], but returns why it did not go (null = sent). */
    suspend fun sendKeyOutcome(key: String, text: String): TgFail? {
        if (!connected) return TgFail.NOT_CONNECTED
        val chat = AppSettings.telegramChat("k_$key") ?: run { refresh(); AppSettings.telegramChat("k_$key") } ?: return TgFail.NOT_LINKED
        return sendOutcome(chat, text)
    }

    /** [text] may use <b>bold</b> (Telegram HTML); anything typed by people must go through [esc]. */
    suspend fun send(chat: Long, text: String): Boolean = sendOutcome(chat, text) == null

    /** Null when the message went; otherwise the reason. */
    suspend fun sendOutcome(chat: Long, text: String): TgFail? = withContext(Dispatchers.IO) {
        when {
            !connected -> TgFail.NOT_CONNECTED
            chat == 0L -> TgFail.NOT_LINKED
            else -> try {
                call("sendMessage", mapOf("chat_id" to "$chat", "text" to text, "parse_mode" to "HTML"))
                null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failOf(e)
            }
        }
    }

    private fun failOf(e: Exception): TgFail = when {
        e is TgApiException && e.code == 403 -> TgFail.BLOCKED
        e is TgApiException && e.code == 429 -> TgFail.BUSY
        e is TgApiException && e.code == 400 && e.message.orEmpty().contains("chat not found", ignoreCase = true) -> TgFail.NOT_LINKED
        e is java.net.SocketTimeoutException || e is java.io.InterruptedIOException -> TgFail.TIMEOUT
        e is java.io.IOException -> TgFail.OFFLINE
        else -> TgFail.OTHER
    }

    /** Sends a receipt PDF to a connected person (s12 / m3). */
    suspend fun sendReceipt(key: String, file: java.io.File, caption: String): Boolean {
        val chat = AppSettings.telegramChat("k_$key") ?: return false
        return sendDocument(chat, file, caption)
    }

    suspend fun sendDocument(chat: Long, file: java.io.File, caption: String): Boolean = withContext(Dispatchers.IO) {
        connected && chat != 0L && runCatching { call("sendDocument", mapOf("chat_id" to "$chat", "caption" to caption, "parse_mode" to "HTML"), file) }.isSuccess
    }

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /**
     * Every Telegram button in the app: sends through the bot, or says why it can't
     * (bot not connected, no @username saved, or the person hasn't pressed Start yet).
     */
    fun sendOrExplain(ctx: Context, key: String, mobile: String, text: String) {
        fun toast(m: String) = android.widget.Toast.makeText(ctx, m, android.widget.Toast.LENGTH_LONG).show()
        if (!connected) { toast("Connect your Telegram bot first: Settings → Telegram bot → Connect"); return }
        scope.launch {
            val fail = sendKeyOutcome(key, text)
            SentLog.record(key, "", "Message", "", fail, text, false)
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                when {
                    fail == null -> toast("Sent on Telegram ✓")
                    mobile.isBlank() || ctx !is android.app.Activity -> toast("Not sent on Telegram. ${fail.words}")
                    else -> askWhatsApp(ctx, fail, mobile, key)
                }
            }
        }
    }

    /** After a Telegram failure: WhatsApp opens only if the owner taps the button that says so. */
    private fun askWhatsApp(ctx: Context, fail: TgFail, mobile: String, key: String) {
        android.app.AlertDialog.Builder(ctx)
            .setTitle("Not sent on Telegram")
            .setMessage(fail.words)
            .setPositiveButton("Send on WhatsApp instead") { _, _ -> Contact.whatsapp(ctx, mobile, invite(key)) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Sends to a student by @username; false if they have not pressed Start yet. */
    suspend fun sendTo(username: String, text: String): Boolean {
        if (!connected || username.isBlank()) return false
        val chat = AppSettings.telegramChat(username) ?: run { refresh(); AppSettings.telegramChat(username) } ?: return false
        return send(chat, text)
    }

    /** After a student pays: the receipt, if receipts are switched on and the student is linked. Runs in the background. */
    fun studentPaid(ctx: Context, studentId: Long, amount: Long, mode: String, paymentId: Long = 0) {
        if (!connected || !AppSettings.tgReceipt) return
        scope.launch {
            val dao = AppDb.get(ctx).students()
            val st = dao.allStudents().firstOrNull { it.id == studentId } ?: return@launch
            val chat = AppSettings.telegramChat("k_s$studentId") ?: run { refresh(); AppSettings.telegramChat("k_s$studentId") } ?: return@launch
            val pos = studentsWithFeesNow(dao).firstOrNull { it.id == studentId } ?: return@launch
            val no = "${AppSettings.receiptPrefix}-S${paymentId.toString().padStart(5, '0')}"
            val text = receiptText(no, st.name, amount, mode, st.course + if (st.batch.isNotBlank()) " · ${st.batch}" else "",
                pos.totalFee, pos.paid, pos.nextDue, pos.nextDueAmount)
            val pdf = runCatching {
                receiptPdf(ctx, ReceiptData(no, today(), "FEE RECEIPT", st.name,
                    listOf("Mobile" to "+91 ${st.mobile}"),
                    amount, listOf("Total fee" to rupees(pos.totalFee), "Paid so far" to rupees(pos.paid), "Balance" to rupees((pos.totalFee - pos.paid).coerceAtLeast(0))),
                    forText = "${st.course} course fee" + if (st.batch.isNotBlank()) " · ${st.batch} batch" else "", forSub = mode,
                    nextAmount = if (pos.nextDue != null) pos.nextDueAmount else 0L, nextDue = pos.nextDue))
            }.getOrNull()
            // shown first (Send / Don't send); the receipt goes out, with its PDF, only when Send is pressed
            propose(Draft("Send receipt on Telegram", "To ${st.name} · +91 ${st.mobile}", plain(text), if (pdf != null) "The PDF receipt goes with it." else "", false) { _ ->
                scope.launch {
                    val ok = (pdf != null && sendDocument(chat, pdf, text)) || send(chat, text)
                    SentLog.record("s$studentId", st.name, "Receipt", "", if (ok) null else TgFail.OTHER, text, false)
                    withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, if (ok) "Receipt sent on Telegram ✓" else "Could not send the receipt on Telegram", android.widget.Toast.LENGTH_LONG).show() }
                }
            })
        }
    }

    /** The receipt as a Telegram message (bold labels, one fact per line). */
    fun receiptText(no: String, name: String, amount: Long, mode: String, course: String, total: Long, paid: Long, nextDue: Long?, nextAmount: Long) = buildString {
        append("🧾 <b>FEE RECEIPT</b>\n<b>${esc(AppSettings.academyName)}</b>\n")
        append("━━━━━━━━━━━━━━\n")
        append("Receipt no: <b>$no</b>\n")
        append("Date: ${today().asDate()}\n")
        append("Student: <b>${esc(name)}</b>\n")
        if (course.isNotBlank()) append("Course: ${esc(course)}\n")
        append("━━━━━━━━━━━━━━\n")
        append("Amount paid: <b>${rupees(amount)}</b>" + (if (mode.isNotBlank()) " (${esc(mode)})" else "") + "\n")
        if (total > 0) append("Total fee: ${rupees(total)}\nPaid so far: ${rupees(paid)}\nBalance: <b>${rupees((total - paid).coerceAtLeast(0))}</b>\n")
        if (nextDue != null && nextAmount > 0) append("Next due: <b>${rupees(nextAmount)}</b> on ${nextDue.asDate()}\n")
        append("━━━━━━━━━━━━━━\nThank you! 🙏 धन्यवाद!")
    }
}
