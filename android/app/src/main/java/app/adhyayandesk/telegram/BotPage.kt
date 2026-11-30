package app.adhyayandesk.telegram

import androidx.compose.material.icons.rounded.History
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.adhyayandesk.AppSettings
import app.adhyayandesk.ai.TapUnlock
import androidx.compose.runtime.saveable.rememberSaveable
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.home.Go
import app.adhyayandesk.students.rupees
import app.adhyayandesk.ui.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val Sky700 = Color(0xFF0369A1); private val Sky50 = Color(0xFFF0F9FF); private val Sky200 = Color(0xFFBAE6FD)

/** "Telegram Bot & Settings" (the prototype's last tab), plus the rest of "More". */
@Composable
fun BotPage(onGo: (Go, Long) -> Unit, onBack: () -> Unit = {}, onMessages: () -> Unit = {}, topContent: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var showOwner by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    if (showLog) { SentLogScreen { showLog = false }; return }
    val db = remember { AppDb.get(ctx) }
    val students by db.students().students().collectAsStateWithLifecycle(emptyList())
    var token by remember { mutableStateOf(AppSettings.botToken) }
    var showToken by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var linked by remember { mutableIntStateOf(TelegramBot.linkedCount()) }
    var preview by remember { mutableStateOf("receipt") }
    val connected = TelegramBot.connected
    var showPeople by remember { mutableStateOf(false) }
    if (showPeople) { ConnectedPeoplePage { showPeople = false; linked = TelegramBot.linkedCount() }; return }
    LaunchedEffect(connected) { if (connected) linked = TelegramBot.refresh() }

    HeroPage("Telegram bot", if (connected) "@${AppSettings.botName} · Connected ✓" else "Bot not connected yet", onBack = onBack,
        actions = {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x400EA5E9)).border(1.dp, Color(0x4D7DD3FC), RoundedCornerShape(14.dp)), Alignment.Center) {
                Icon(TelegramPlane, null, tint = Sky200, modifier = Modifier.size(20.dp))
            }
        }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            topContent()
            if (!connected) Card("Connect your Telegram bot") {
                Text("1. In Telegram, open @BotFather and send /newbot. Give it a name, e.g. Vidyadhan Academy Bot.\n" +
                    "2. BotFather replies with a token (a long code). Copy it and paste it here.\n" +
                    "3. Share your bot's join link in the students' group. Each student presses Start and taps “Share my phone number”; the app matches it to their mobile and connects them.",
                    style = MaterialTheme.typography.bodySmall, color = Brand.Slate600)
                Field(token, { token = it.trim() }, "Bot token", Icons.Rounded.Key, secret = !showToken, trailing = {
                    IconButton(onClick = { showToken = !showToken }) {
                        Icon(if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (showToken) "Hide token" else "Show token")
                    }
                })
                PrimaryButton("Connect", {
                    scope.launch { status = TelegramBot.connect(token).fold({ "Connected to @$it ✓" }, { "Could not connect: ${it.message}" }) }
                }, Modifier.fillMaxWidth(), enabled = token.length > 20, icon = Icons.Rounded.Link)
                status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = if (it.endsWith("✓")) Brand.Green700 else Brand.Red600) }
            } else Card("Your bot", trailing = { Text("Live Bot API", Modifier.clip(RoundedCornerShape(50)).background(Brand.Green50).padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Green700) }) {
                val withTg = students.count { it.leftOn == null && it.telegram.isNotBlank() }
                Text("New connections are picked up every 15 minutes.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate600)
                Text(if (AppSettings.botOwnerChat != 0L) "Owner set ✓ · test messages come to you" else "No owner yet. Set one to get test messages and the daily summary.",
                    style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                Text(if (AppSettings.botStaffChat != 0L) "Staff group connected ✓" else "For the staff digest: add the bot to your staff group and send /staff there.",
                    style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Share bot link", {
                        val msg = "${AppSettings.academyName}: get your fee receipts, reminders and MPSC updates on Telegram. Open ${TelegramBot.joinLink}, press Start, then tap “Share my phone number”."
                        runCatching { ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, msg), "Share bot link")) }
                    },
                        Modifier.fillMaxWidth(), icon = Icons.Rounded.Share)
                    SoftButton("Refresh now", { scope.launch { linked = TelegramBot.refresh() } }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh)
                    SoftButton(if (AppSettings.botOwnerChat != 0L) "Change owner" else "Set owner", {
                        AppSettings.botOwnerCode = (100000..999999).random().toString()
                        showOwner = true
                    }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Person)
                }
            }

            if (showOwner) ConfirmDialog("Set the owner", "Open your bot in Telegram and send this message:\n\n/owner ${AppSettings.botOwnerCode}", "Copy",
                onConfirm = {
                    runCatching { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("owner", "/owner ${AppSettings.botOwnerCode}")) }
                    showOwner = false
                }, onDismiss = { showOwner = false })

            // who is connected: one row; the list opens on its own page
            if (connected) {
                val keys = TelegramBot.linkedKeys()
                val groups = listOf(AppSettings.botStudentsChat, AppSettings.botStaffChat).count { it != 0L }
                val sub = listOfNotNull(keys.count { it.startsWith("s") }.takeIf { it > 0 }?.let { "$it student${if (it == 1) "" else "s"}" },
                    keys.count { it.startsWith("m") }.takeIf { it > 0 }?.let { "$it Abhyasika" },
                    keys.count { it.startsWith("e") }.takeIf { it > 0 }?.let { "$it enquir${if (it == 1) "y" else "ies"}" },
                    groups.takeIf { it > 0 }?.let { "$it group${if (it == 1) "" else "s"}" },
                    if (AppSettings.botOwnerChat != 0L) "you" else null).joinToString(" · ").ifBlank { "No one yet: share the bot link" }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White).border(1.dp, Brand.Line, RoundedCornerShape(22.dp))
                    .clickable { showPeople = true }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Sky50), Alignment.Center) { Icon(Icons.Rounded.Groups, null, tint = Sky700) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Telegram people · $linked connected", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink)
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Brand.Slate400)
                }
                var askDisconnect by remember { mutableStateOf(false) }
                SoftButton("Disconnect", { askDisconnect = true }, Modifier.fillMaxWidth(), color = Brand.Red600, icon = Icons.Rounded.LinkOff)
                if (askDisconnect) ConfirmDialog("Disconnect the bot?", "", "Disconnect", danger = true,
                    onConfirm = { askDisconnect = false; TelegramBot.disconnect(); token = "" }, onDismiss = { askDisconnect = false })
            }

            Card("Links and files for new students") {
                var unlocked by rememberSaveable { mutableStateOf(false) }
                val haptic = LocalHapticFeedback.current
                val tap = remember { TapUnlock() }
                var hint by remember { mutableStateOf<String?>(null) }
                var confirmSend by remember { mutableStateOf(false) }
                // locked by default: ten quick taps on the lock unlock it, like the API keys. No text says how.
                Row(Modifier.fillMaxWidth().clickable(enabled = !unlocked) {
                    if (tap.tap()) { unlocked = true; hint = null; tap.reset(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) } else hint = tap.hint()
                }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, if (unlocked) "Unlocked" else "Locked",
                        tint = if (unlocked) Brand.Saffron600 else Brand.Green600, modifier = Modifier.size(18.dp))
                }
                Text("Sent to every new student.",
                    style = MaterialTheme.typography.bodySmall, color = Brand.Slate600)
                if (!unlocked) {
                    Text(if (AppSettings.groupLink.isBlank()) "Group link: not set" else "Group link: ${AppSettings.groupLink}",
                        style = MaterialTheme.typography.bodyMedium, color = Brand.Ink)
                    for (i in 0 until WelcomeFiles.SLOTS) {
                        val has = WelcomeFiles.has(ctx, i)
                        Text(if (has) "${AppSettings.welcomeName(i).ifBlank { "Document ${i + 1}" }}: file set" else "File ${i + 1}: not set",
                            style = MaterialTheme.typography.bodyMedium, color = Brand.Ink)
                    }
                } else {
                    var group by remember { mutableStateOf(AppSettings.groupLink) }
                    val groupOk = group.isBlank() || group.startsWith("https://t.me/") || group.startsWith("https://telegram.me/")
                    val groupSaved = group == AppSettings.groupLink
                    OutlinedTextField(group, { group = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Academy group link") }, isError = !groupOk,
                        supportingText = { Text(if (!groupOk) "Must start with https://t.me/" else if (groupSaved) "Saved" else "Tap Save to keep this link") })
                    PrimaryButton(if (groupSaved) "Saved" else "Save group link", {
                        AppSettings.groupLink = group
                        android.widget.Toast.makeText(ctx, "Group link saved", android.widget.Toast.LENGTH_SHORT).show()
                    }, Modifier.fillMaxWidth(), enabled = !groupSaved && groupOk)
                    Text("PDF files", style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                    for (i in 0 until WelcomeFiles.SLOTS) WelcomeFileRow(i)
                    SoftButton("Send the current files to everyone connected", { confirmSend = true }, Modifier.fillMaxWidth(),
                        color = Brand.Blue700, icon = Icons.AutoMirrored.Rounded.Send)
                    Text("Use this after you replace a PDF. Students who connected before will get the new file.",
                        style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    SoftButton("Lock again", { unlocked = false }, Modifier.fillMaxWidth(), color = Brand.Slate600, icon = Icons.Rounded.Lock)
                    if (confirmSend) ConfirmDialog("Send the files to everyone?", "Every connected student gets the current PDFs in Telegram.", "Send",
                        onConfirm = {
                            confirmSend = false
                            scope.launch {
                                val (sent, total) = TelegramBot.sendFilesToAll()
                                android.widget.Toast.makeText(ctx, "Files sent to $sent of $total people", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }, onDismiss = { confirmSend = false })
                }
            }
            Card("Automated Telegram workflows") {
                Toggle("Fee receipt on Telegram", "After each payment, shows the receipt. You press Send.", AppSettings.tgReceipt, connected) { AppSettings.tgReceipt = it }
                Toggle("Fee and seat reminders", "2 days before and on the due date, at ${"%02d:%02d".format(AppSettings.reminderHour, AppSettings.reminderMinute)}", AppSettings.tgDue, connected) { AppSettings.tgDue = it }
                Toggle("Birthday wishes", "Sent on the birthday at ${"%02d:%02d".format(AppSettings.reminderHour, AppSettings.reminderMinute)}, in the language below", AppSettings.tgBirthday, connected) { AppSettings.tgBirthday = it }
                Segmented(listOf("mr" to "मराठी", "en" to "English"), AppSettings.tgBirthdayLang, { AppSettings.tgBirthdayLang = it }, Modifier.fillMaxWidth())
                Toggle("Abhyasika members", "Birthday wishes and seat reminders, on their own Telegram or the one of the student they are", AppSettings.tgMembers, connected) { AppSettings.tgMembers = it }
                Toggle("Counselor enquiry follow-up digest", "Notify staff Telegram group of today's follow-ups", AppSettings.tgEnquiry, connected) { AppSettings.tgEnquiry = it }
            }

            SoftButton("Sent messages", { showLog = true }, Modifier.fillMaxWidth(), icon = Icons.Rounded.History)

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Card(title: String, trailing: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Brand.Ink)
            trailing()
        }
        content()
    }
}

@Composable
private fun Toggle(title: String, desc: String, value: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(value) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Brand.Ink)
            Text(desc, style = MaterialTheme.typography.labelSmall, color = Brand.Slate500)
        }
        Switch(on, { on = it; onChange(it) }, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = Brand.Blue600))
    }
}

@Composable
private fun PreviewButton(text: String, selected: Boolean, fg: Color, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    Text(text, modifier.clip(RoundedCornerShape(12.dp)).background(bg).border(if (selected) 2.dp else 1.dp, fg.copy(alpha = if (selected) 0.8f else 0.3f), RoundedCornerShape(12.dp))
        .clickable(onClick = onClick).padding(vertical = 9.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = fg, textAlign = TextAlign.Center, maxLines = 1)
}

@Composable
private fun Tariff(name: String, value: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = color)
        Text(value, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = color)
    }
    HorizontalDivider(color = Brand.Line)
}

/** One PDF slot: the name students see, the file currently set, and Choose / Replace / Remove. */
@Composable
private fun WelcomeFileRow(i: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var caption by remember(i) { mutableStateOf(AppSettings.welcomeName(i)) }
    val file = remember(version) { WelcomeFiles.file(ctx, i) }
    val has = remember(version) { WelcomeFiles.has(ctx, i) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } } }.isSuccess
            }
            if (ok) {
                if (caption.isBlank()) { caption = "Document ${i + 1}"; AppSettings.setWelcomeName(i, caption) }
                version++
            }
            android.widget.Toast.makeText(ctx, if (ok) "PDF saved. New students get it after they connect." else "Could not read that file. Try another PDF.",
                android.widget.Toast.LENGTH_LONG).show()
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, Brand.Line, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(caption, { caption = it; AppSettings.setWelcomeName(i, it) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("File ${i + 1} name for students, e.g. Syllabus") })
        Text(if (has) "Current file: ${file.length() / 1024} KB" else "No file yet", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton(if (has) "Replace PDF" else "Choose PDF", { picker.launch(arrayOf("application/pdf")) }, Modifier.weight(1f), color = Brand.Blue700)
            if (has) SoftButton("Remove", { file.delete(); version++ }, Modifier.weight(1f), color = Brand.Red600)
        }
    }
}
