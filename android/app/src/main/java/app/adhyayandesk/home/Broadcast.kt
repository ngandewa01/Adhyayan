package app.adhyayandesk.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.adhyayandesk.AppSettings
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.students.*
import app.adhyayandesk.telegram.TelegramBot
import app.adhyayandesk.ui.*

private data class Person(val key: String, val name: String, val mobile: String, val photo: String)

/** A question to confirm before anything goes out. [yes] is the label of the button that sends. */
private class Ask(val title: String, val body: String, val yes: String = "Yes", val action: () -> Unit)

/**
 * Broadcasts run here, on the app's own scope, so leaving the Broadcast screen does not stop a send in progress.
 */
object BroadcastRun {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = MutableStateFlow<Pair<Int, Int>?>(null)
    /** (done, total) while Telegram messages are going out; null when idle. */
    val progress: StateFlow<Pair<Int, Int>?> = busy

    /** Runs one short send (a single group post) on the app's scope. */
    fun launch(block: suspend () -> Unit) { scope.launch { block() } }

    /** Sends one Telegram message per (key, text), one after another, then a toast with how many failed. */
    fun telegram(app: Context, jobs: List<Pair<String, String>>) {
        if (busy.value != null) { android.widget.Toast.makeText(app, "A broadcast is already sending. Wait for it to finish.", android.widget.Toast.LENGTH_LONG).show(); return }
        busy.value = 0 to jobs.size
        scope.launch {
            var failed = 0
            jobs.forEachIndexed { i, (key, text) ->
                if (TelegramBot.sendKeyOutcome(key, text) != null) failed++
                busy.value = (i + 1) to jobs.size
            }
            busy.value = null
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(app, "Sent to ${jobs.size - failed} on Telegram" + if (failed > 0) " · $failed could not be sent" else " ✓", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}

private val presets: List<Triple<String, String, String>> get() = listOf(
    Triple("Holiday", "नमस्कार {name}, उद्या अकॅडमीला सुट्टी आहे. परवापासून वर्ग नेहमीप्रमाणे सुरू राहतील. — ${AppSettings.academyName}",
        "Hello {name}, the academy is closed tomorrow. Classes continue as usual the day after. — ${AppSettings.academyName}"),
    Triple("Test", "नमस्कार {name}, रविवारी सकाळी १० वाजता सराव परीक्षा आहे. वेळेवर उपस्थित राहा. — ${AppSettings.academyName}",
        "Hello {name}, there is a practice test on Sunday at 10 am. Please be on time. — ${AppSettings.academyName}"),
    Triple("Fees", "नमस्कार {name}, कृपया तुमची थकित फी लवकरात लवकर भरावी. धन्यवाद. — ${AppSettings.academyName}",
        "Hello {name}, please pay your pending fee at the earliest. Thank you. — ${AppSettings.academyName}"),
    Triple("New batch", "नमस्कार {name}, नवीन बॅच लवकरच सुरू होत आहे. प्रवेशासाठी संपर्क करा. — ${AppSettings.academyName}",
        "Hello {name}, a new batch starts soon. Contact us for admission. — ${AppSettings.academyName}"),
)

private fun forEveryone(text: String, marathi: Boolean) = text.replace("{name}", if (marathi) "सर्व विद्यार्थ्यांनो" else "everyone")

/** The full number, so it can be checked. Ten digits read as +91 xxxxx xxxxx. */
fun fmtMobile(m: String): String = if (m.length == 10 && m.all { it.isDigit() }) "+91 ${m.substring(0, 5)} ${m.substring(5)}" else m

private fun firstName(p: Person?): String = p?.name?.substringBefore(' ') ?: "Name"

/** One person per phone number: two students who share a phone count once. People with no number are never merged. */
private fun uniq(list: List<Person>): List<Person> = list.distinctBy { it.mobile.ifBlank { it.key } }

@Composable
private fun ChannelTag(telegram: Boolean) {
    Text(if (telegram) "Telegram" else "WhatsApp",
        Modifier.clip(RoundedCornerShape(50)).background(if (telegram) Color(0xFFE6F4FB) else Brand.Green50).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall, color = if (telegram) Color(0xFF0C6A9A) else Brand.Green700, maxLines = 1)
}

@Composable
private fun ChannelCard(title: String, sub: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White)
            .border(if (selected) 2.dp else 1.dp, if (selected) Brand.Blue700 else Brand.Line, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) Brand.Ink else Brand.Slate400)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        }
    }
}

@Composable
fun BroadcastScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val db = AppDb.get(ctx)
    val students by remember { studentsWithFees(db.students()) }.collectAsStateWithLifecycle(emptyList())
    val enquiries by db.enquiries().all().collectAsStateWithLifecycle(emptyList())
    val running by BroadcastRun.progress.collectAsState()

    var aud by rememberSaveable { mutableStateOf("students") }
    var step by rememberSaveable { mutableIntStateOf(1) } // 1 = who, 2 = how and message
    var search by rememberSaveable { mutableStateOf("") }
    var marathi by rememberSaveable { mutableStateOf(true) }
    var preset by rememberSaveable { mutableStateOf(presets.first().first) }
    var textMr by rememberSaveable { mutableStateOf(presets.first().second) }
    var textEn by rememberSaveable { mutableStateOf(presets.first().third) }
    var edited by rememberSaveable { mutableStateOf(false) }
    var personal by rememberSaveable { mutableStateOf(true) }
    var channel by rememberSaveable { mutableStateOf("telegram") }
    val excluded = remember { mutableStateListOf<String>() }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var replaceAsk by remember { mutableStateOf<(() -> Unit)?>(null) }

    BackHandler { if (step == 2) step = 1 else onClose() }
    HideBottomNav()

    val t = today()
    val cur = students.filter { it.current }
    val allP = uniq(cur.map { Person("s${it.id}", it.name, it.mobile, it.photo) })
    val dueP = uniq(cur.filter { it.nextDue != null && it.nextDue <= t }.map { Person("s${it.id}", it.name, it.mobile, it.photo) })
    val enqP = uniq(enquiries.filter { it.status == "NEW" || it.status == "CONTACTED" }.map { Person("e${it.id}", it.name, it.mobile, "") })
    val audLabels = listOf("students" to "All students (${allP.size})", "due" to "Fees due (${dueP.size})", "enquiries" to "Open enquiries (${enqP.size})")
    val people = when (aud) { "due" -> dueP; "enquiries" -> enqP; else -> allP }
    val q = search.trim()
    val shown = people.filter { q.isEmpty() || it.name.contains(q, true) || it.mobile.contains(q) }
    val chosen = people.filter { it.key !in excluded }
    val tgPeople = chosen.filter { TelegramBot.isLinked(it.key) }
    val tgOk = TelegramBot.connected
    val n = chosen.size
    val tg = tgPeople.size
    // WhatsApp and SMS can only reach people with a number; people with none are never counted there
    val reach = chosen.filter { it.mobile.isNotBlank() }
    val noNumber = chosen.count { it.mobile.isBlank() && !TelegramBot.isLinked(it.key) }
    // group posts go to the whole group, so they are offered only for all students with nobody unticked
    val wholeList = aud == "students" && excluded.isEmpty()
    val nSend = if (channel == "telegram") tg else reach.size
    val text = if (marathi) textMr else textEn
    // WhatsApp progress is kept against this exact list, so it resumes after leaving the screen.
    val sig = chosen.joinToString(",") { it.key } + "|" + channel
    val place = if (AppSettings.broadcastSig == sig) AppSettings.broadcastPlace else -1
    fun setPlace(i: Int) { AppSettings.broadcastSig = sig; AppSettings.broadcastPlace = i }

    fun setText(v: String) { if (marathi) textMr = v else textEn = v; edited = true }
    fun applyPreset(k: String) {
        preset = k
        val p = presets.firstOrNull { it.first == k }
        if (p != null) { textMr = p.second; textEn = p.third } else { textMr = ""; textEn = "" }
        edited = false
    }
    fun guardPreset(k: String) { if (edited) replaceAsk = { applyPreset(k) } else applyPreset(k) }
    fun postGroup(chat: Long, where: String) {
        ask = Ask("Post this in the $where?", "The message goes to the whole group once.", "Post in the $where") {
            BroadcastRun.launch {
                val ok = TelegramBot.send(chat, TelegramBot.esc(forEveryone(text, marathi)))
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(ctx, if (ok) "Posted in the $where ✓" else "Could not post. Is the bot still in the $where?", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    HeroPage("Broadcast", "One message to many people", onBack = onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.height(4.dp))
            // step bar: where you are, and jump back to change who gets it
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Brand.Slate50).padding(4.dp)) {
                listOf(1 to "1. Who (${n})", 2 to "2. How and message").forEach { (num, label) ->
                    Text(label, Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (step == num) Brand.Blue700 else Color.Transparent)
                        .clickable { if (num == 1 || n > 0) step = num }.padding(vertical = 9.dp),
                        style = MaterialTheme.typography.labelLarge, color = if (step == num) Color.White else Brand.Slate600,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }

            if (step == 1) {
                FormCard("Who should get it?", Icons.Rounded.Groups, Brand.Blue600) {
                    ChoicePills(audLabels.map { it.second }, audLabels.first { it.first == aud }.second,
                        { lbl -> aud = audLabels.first { it.second == lbl }.first; excluded.clear() })
                    Text("Counts are people. Two students who share a phone number count once.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("Search name or number") }, leadingIcon = { Icon(Icons.Rounded.Search, null) })
                    if (shown.isEmpty()) Text("Nobody matches this search.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    else {
                        val allOn = shown.all { it.key !in excluded }
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, Brand.Line, RoundedCornerShape(18.dp))) {
                            androidx.compose.foundation.layout.Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (allOn) excluded.addAll(shown.map { it.key }.filter { it !in excluded })
                                    else excluded.removeAll(shown.map { it.key }.toSet())
                                }.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(allOn, { })
                                Spacer(Modifier.width(6.dp))
                                Text("${shown.count { it.key !in excluded }} of ${shown.size} selected",
                                    style = MaterialTheme.typography.labelLarge, color = Brand.Slate600)
                            }
                            shown.forEach { p ->
                                val on = p.key !in excluded
                                HorizontalDivider(color = Brand.Line)
                                androidx.compose.foundation.layout.Row(
                                    Modifier.fillMaxWidth().clickable { if (on) excluded.add(p.key) else excluded.remove(p.key) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(on, { })
                                    Avatar(p.name, 32.dp, photo = p.photo)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, style = MaterialTheme.typography.bodyMedium, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(fmtMobile(p.mobile), style = MaterialTheme.typography.labelMedium, color = Brand.Slate500, maxLines = 1)
                                    }
                                    ChannelTag(TelegramBot.isLinked(p.key))
                                }
                            }
                        }
                    }
                }
            }

            if (step == 2) {
                FormCard("How it is sent", Icons.AutoMirrored.Rounded.Send, Brand.Green600) {
                    ChannelCard("Telegram",
                        if (tgOk) "$tg of $n use the bot · sent instantly · each gets their own name"
                        else "Connect the bot first: Settings → Telegram bot",
                        channel == "telegram", tgOk && tg > 0) { channel = "telegram" }
                    ChannelCard("WhatsApp, one at a time", "${reach.size} people · about ${reach.size} taps · each gets their own name",
                        channel == "whatsapp", reach.isNotEmpty()) { channel = "whatsapp" }
                    ChannelCard("One SMS", "${reach.size} numbers in your SMS app · everyone sees “everyone”",
                        channel == "sms", reach.isNotEmpty()) { channel = "sms" }
                    if (tgOk && wholeList && AppSettings.botStudentsChat != 0L) OptionRow(Icons.Rounded.Groups, Color(0xFF229ED9),
                        "Or post once in the students’ group", "One post for the whole group") { postGroup(AppSettings.botStudentsChat, "students’ group") }
                    if (tgOk && wholeList && AppSettings.botStaffChat != 0L) OptionRow(Icons.Rounded.Groups, Color(0xFF0369A1),
                        "Or post once in the staff group", "One post for the staff group") { postGroup(AppSettings.botStaffChat, "staff group") }
                }

                FormCard("Message", Icons.Rounded.EditNote, Brand.Saffron600) {
                    Segmented(listOf("mr" to "मराठी", "en" to "English"), if (marathi) "mr" else "en", { marathi = it == "mr" })
                    ChoicePills(presets.map { it.first } + "Custom", preset, { k -> guardPreset(k) })
                    Field(text, { setText(it) }, if (marathi) "मराठी" else "English", singleLine = false, minLines = 4,
                        supporting = "{name} becomes the first name. In a group post or SMS it becomes “everyone”.")
                }

                FormCard("Preview", Icons.Rounded.Visibility, Brand.Blue600) {
                    if (channel != "sms") Segmented(listOf("personal" to "Each person", "group" to "Group"),
                        if (personal) "personal" else "group", { personal = it == "personal" })
                    else Text("SMS sends one message to everyone, so the preview shows “everyone”.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    val who = if (channel != "sms" && personal) firstName(chosen.firstOrNull()) else if (marathi) "सर्व विद्यार्थ्यांनो" else "everyone"
                    MessageBubble(text.replace("{name}", who), marathi)
                }

                if (channel == "whatsapp" && place >= 0) FormCard("WhatsApp", WhatsAppGlyph, Brand.WhatsAppDark) {
                    if (place < reach.size) {
                        val cur2 = reach[place]
                        Text("Person ${place + 1} of ${reach.size}", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                        Text(cur2.name, style = MaterialTheme.typography.titleLarge, color = Brand.Ink)
                        Text(fmtMobile(cur2.mobile), style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SoftButton("Skip", { setPlace(place + 1) }, Modifier.weight(1f), color = Brand.Slate600)
                            PrimaryButton("Open WhatsApp", {
                                Contact.whatsapp(ctx, cur2.mobile, text.replace("{name}", firstName(cur2)))
                                setPlace(place + 1)
                            }, Modifier.weight(1.6f), icon = WhatsAppGlyph)
                        }
                        Text("Your place is kept. Come back here any time and carry on.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    } else {
                        Text("Done. WhatsApp was opened for all ${reach.size}.", style = MaterialTheme.typography.titleSmall, color = Brand.Green700)
                        SoftButton("Close", { setPlace(-1) }, Modifier.fillMaxWidth(), color = Brand.Slate600)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        // sticky bar: what will happen, and one button
        val waBusy = channel == "whatsapp" && place >= 0
        val canSend = nSend > 0 && !waBusy && running == null && (channel != "telegram" || tgOk)
        val sendLabel = when (channel) {
            "telegram" -> "Send on Telegram to $tg"
            "whatsapp" -> "Start WhatsApp for ${reach.size}"
            else -> "Open SMS with ${reach.size} numbers"
        }
        val sendSub = when (channel) {
            "telegram" -> if (n - tg > 0) "The other ${n - tg} use no bot and get nothing" else "Everyone here is on the bot"
            "whatsapp" -> "One at a time. You tap Send in WhatsApp each time."
            else -> "Students see “everyone”, not their own name."
        }
        val step1Sub = "$tg on Telegram · ${n - tg - noNumber} on WhatsApp or SMS" + if (noNumber > 0) " · $noNumber with no number" else ""
        val sendingSub = running?.let { (done, all) -> "Sending $done of $all…" }
        Row(Modifier.fillMaxWidth().background(Color.White).border(1.dp, Brand.Line).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (step == 1) "$n people selected" else sendLabel, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink)
                Text(if (step == 1) step1Sub else (sendingSub ?: sendSub),
                    style = MaterialTheme.typography.labelSmall, color = Brand.Slate500)
            }
            if (step == 2) {
                SoftButton("Back", { step = 1 }, Modifier.width(96.dp), color = Brand.Slate600)
                PrimaryButton("Send", {
                    val question: Ask = when (channel) {
                        "telegram" -> Ask("Send to $tg people on Telegram?", "Each person gets it with their own name.", "Send to $tg on Telegram") {
                            val jobs = tgPeople.map { p -> p.key to TelegramBot.esc(text.replace("{name}", firstName(p))) }
                            BroadcastRun.telegram(ctx.applicationContext, jobs)
                        }
                        "whatsapp" -> Ask("Start WhatsApp for ${reach.size} people?", "WhatsApp opens for each person in turn. Tap Send in WhatsApp each time.", "Send to ${reach.size} by WhatsApp") { setPlace(0) }
                        else -> Ask("Open the SMS app with ${reach.size} numbers?", "Students will see “everyone”, not their own name.", "Send to ${reach.size} by SMS") {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + reach.joinToString(";") { it.mobile }))
                                .putExtra("sms_body", forEveryone(text, marathi))) }
                        }
                    }
                    ask = question
                }, Modifier.width(120.dp), enabled = canSend, icon = Icons.AutoMirrored.Rounded.Send)
            } else {
                PrimaryButton("Continue", { step = 2 }, Modifier.width(150.dp), enabled = n > 0, icon = Icons.AutoMirrored.Rounded.Send)
            }
        }
    }

    ask?.let { a -> ConfirmDialog(a.title, a.body, a.yes, onConfirm = { ask = null; a.action() }, onDismiss = { ask = null }) }
    replaceAsk?.let { _ ->
        ConfirmDialog("Replace your edited text?", "Choosing a message replaces the text you typed.", "Replace", danger = true,
            onConfirm = { val r = replaceAsk; replaceAsk = null; r?.invoke() }, onDismiss = { replaceAsk = null })
    }
}
