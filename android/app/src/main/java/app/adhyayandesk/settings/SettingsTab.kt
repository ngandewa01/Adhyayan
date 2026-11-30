package app.adhyayandesk.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.adhyayandesk.AppSettings
import app.adhyayandesk.ai.AiRouter
import app.adhyayandesk.ai.NewsPage
import app.adhyayandesk.cloud.Cloud
import app.adhyayandesk.cloud.Devices
import app.adhyayandesk.cloud.Sync
import app.adhyayandesk.home.Go
import app.adhyayandesk.data.APP_DB_VERSION
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.library.LibraryViewModel
import app.adhyayandesk.library.allSeats
import app.adhyayandesk.lock.LockStore
import app.adhyayandesk.notify.Reminders
import app.adhyayandesk.students.asDate
import app.adhyayandesk.students.rupees
import app.adhyayandesk.students.today
import app.adhyayandesk.telegram.BotPage
import app.adhyayandesk.telegram.TelegramBot
import app.adhyayandesk.ui.*
import app.adhyayandesk.update.UpdateInfo
import app.adhyayandesk.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Settings, as in the approved mock: a home list grouped by topic, and one screen per topic. */
private enum class Page(val title: String) {
    Main(""), Academy("Academy details"), Courses("Courses & fees"), CourseList("Course list"), BatchList("Batch list"),
    Messages("Message templates"), Reminders("Reminders"), Library("Seats & lockers"), Backup("Backup & restore"),
    Updates("Updates & about"), Cloud("Cloud sync & devices"), Telegram("Telegram bot"), News("News & current affairs"),
}

/** The page that Back goes to: the course and batch lists go back to Courses, every other page to the Settings home. */
private fun Page.parentPage(): Page = if (this == Page.CourseList || this == Page.BatchList) Page.Courses else Page.Main

@Composable
fun SettingsTab(lock: LockStore, openBackup: Boolean = false, onOpened: () -> Unit = {}, onClose: () -> Unit = {}, asTab: Boolean = false,
                onGo: (app.adhyayandesk.home.Go, Long) -> Unit = { _, _ -> }) {
    var page by rememberSaveable { mutableStateOf(Page.Main) }
    val homeScroll = rememberScrollState() // kept here, so coming back lands where you left
    LaunchedEffect(openBackup) { if (openBackup) { page = Page.Backup; onOpened() } }
    if (!asTab || page != Page.Main) HideBottomNav()
    BackHandler(enabled = !asTab || page != Page.Main) { if (page != Page.Main) page = page.parentPage() else onClose() }
    AnimatedContent(page, transitionSpec = {
        if (targetState == Page.Main) (slideInHorizontally { -it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { it / 5 } + fadeOut())
        else (slideInHorizontally { it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 5 } + fadeOut())
    }, label = "settings") { p ->
        when (p) {
            Page.Main -> MainPage(lock, if (asTab) null else onClose, onGo, homeScroll) { page = it }
            Page.Telegram -> BotPage(onGo, onBack = { page = Page.Main }, onMessages = { page = Page.Messages }, topContent = { TelegramChecklist() })
            Page.News -> NewsPage("SET") { page = Page.Main }
            else -> HeroPage(p.title, onBack = { page = p.parentPage() }) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Spacer(Modifier.height(4.dp))
                    when (p) {
                        Page.Academy -> AcademyPage()
                        Page.Courses -> CoursesPage { page = it }
                        Page.CourseList -> NameListPage("course", AppSettings.courseList) { AppSettings.courses = it.joinToString(", ") }
                        Page.BatchList -> NameListPage("batch", AppSettings.batchList) { AppSettings.batches = it.joinToString(", ") }
                        Page.Messages -> MessagesPage()
                        Page.Reminders -> RemindersPage()
                        Page.Library -> LibraryPage(onGo)
                        Page.Backup -> BackupPage()
                        Page.Updates -> UpdatesPage()
                        Page.Cloud -> CloudPage()
                        Page.Main, Page.Telegram, Page.News -> {}
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

// ───────────────────────── home list ─────────────────────────

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(title.uppercase(), Modifier.padding(start = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
        Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).clip(RoundedCornerShape(24.dp)), content = content)
    }
}

@Composable
private fun SettingRow(icon: ImageVector, color: Color, title: String, subtitle: String? = null, divider: Boolean = true, trailing: @Composable (() -> Unit)? = null, status: Pair<String, Tone>? = null, onClick: (() -> Unit)? = null) {
    Column {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon, color, 40.dp, filled = true)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (status != null) { Spacer(Modifier.width(8.dp)); StatusChip(status.first, status.second, dot = false); Spacer(Modifier.width(2.dp)) }
            if (trailing != null) trailing() else if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Brand.Slate300)
        }
        if (divider) HorizontalDivider(Modifier.padding(start = 70.dp), color = Brand.Line)
    }
}

@Composable
private fun SyncChip(on: Boolean) {
    Text(if (on) "Sync on" else "Sync off",Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
}

/** Academy name and phone at the top; one tap opens Academy details. */
@Composable
private fun AcademyCard(open: (Page) -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp)).clickable { open(Page.Academy) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LogoBadge(44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(AppSettings.academyName, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1)
            Text(AppSettings.academyPhone.ifBlank { "Add phone and address for receipts" }, style = MaterialTheme.typography.bodySmall, color = Brand.Blue200, maxLines = 1)
        }
        Text("Edit", style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

/** Only what needs doing: an overdue backup and a bot that is not connected. Empty when all is well. */
@Composable
private fun AttentionCard(open: (Page) -> Unit) {
    val days: Long = if (AppSettings.lastBackup == 0L) -1 else today() - AppSettings.lastBackup
    val items = buildList {
        if (days < 0) add(Triple("No backup yet", "Back up", Page.Backup))
        else if (days > 7) add(Triple("Last backup was $days days ago", "Back up", Page.Backup))
        if (!TelegramBot.connected) add(Triple("Telegram bot not connected", "Connect", Page.Telegram))
    }
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brand.Amber50).border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(22.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("NEEDS ATTENTION", style = MaterialTheme.typography.labelMedium, color = Brand.Amber700)
        items.forEach { (text, action, target) ->
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clickable { open(target) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Brand.Amber600))
                Spacer(Modifier.width(10.dp))
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Brand.Ink)
                Text(action, style = MaterialTheme.typography.labelLarge, color = Brand.Blue700)
            }
        }
    }
}

/** One setting that search can find: where it lives (its group) and what tapping it does. */
private class Found(val title: String, val words: String, val group: String, val icon: ImageVector, val color: Color, val run: () -> Unit)

@Composable
private fun MainPage(lock: LockStore, onClose: (() -> Unit)?, onGo: (Go, Long) -> Unit, scroll: ScrollState, open: (Page) -> Unit) {
    val ctx = LocalContext.current
    val rooms by viewModel<LibraryViewModel>().rooms.collectAsStateWithLifecycle()
    var bio by remember { mutableStateOf(lock.biometricOn) }
    var pinDialog by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val (code, version) = remember { Updater.currentVersion(ctx) }
    val cloud = Cloud
    val d = Devices
    // one colour per group, so colour says where you are
    val academyC = Brand.Saffron600; val messagesC = Brand.Blue600; val securityC = Brand.Violet700; val dataC = Brand.Green600; val toolsC = Brand.Slate600
    val backupDays: Long = if (AppSettings.lastBackup == 0L) -1 else today() - AppSettings.lastBackup
    // everything on this screen can be found by search, with its own icon and group
    val index = listOf(
        Found("Courses & fees", "course fee installment late batch", "Academy", Icons.AutoMirrored.Rounded.MenuBook, academyC) { open(Page.Courses) },
        Found("Seats & lockers", "seat room locker hall plan abhyasika", "Academy", Icons.Rounded.EventSeat, academyC) { open(Page.Library) },
        Found("Academy details", "name phone address logo receipt", "Academy", Icons.Rounded.Apartment, academyC) { open(Page.Academy) },
        Found("Telegram bot", "telegram bot connect group link syllabus pdf files", "Messages", TelegramPlane, messagesC) { open(Page.Telegram) },
        Found("Message templates", "template sms whatsapp message", "Messages", Icons.Rounded.Sms, messagesC) { open(Page.Messages) },
        Found("Reminders", "reminders reminder notification time daily follow up", "Messages", Icons.Rounded.NotificationsActive, messagesC) { open(Page.Reminders) },
        Found("Broadcast", "broadcast send message whatsapp sms group", "Messages", Icons.Rounded.Campaign, messagesC) { onGo(Go.Broadcast, 0) },
        Found("Unlock with fingerprint", "fingerprint biometric unlock", "Security", Icons.Rounded.Fingerprint, securityC) { bio = !bio; lock.biometricOn = bio },
        Found("Change PIN", "pin password lock", "Security", Icons.Rounded.Password, securityC) { pinDialog = true },
        Found("Backup & restore", "backup restore drive excel export start fresh delete", "Data", Icons.Rounded.CloudUpload, dataC) { open(Page.Backup) },
        Found("Cloud sync & devices", "cloud google sign in devices phones disconnect main", "Data", Icons.Rounded.CloudSync, dataC) { open(Page.Cloud) },
        Found("Monthly reports", "report reports pdf month year income", "Tools and app", Icons.Rounded.AccountBalanceWallet, toolsC) { onGo(Go.Money, 0) },
        Found("News & current affairs", "mpsc news ai gemini groq key", "Tools and app", Icons.Rounded.AutoAwesome, toolsC) { open(Page.News) },
        Found("Updates & about", "version update app", "Tools and app", Icons.Rounded.SystemUpdate, toolsC) { open(Page.Updates) },
    )
    HeroPage("Settings", onBack = onClose, actions = { SyncChip(cloud.state == Cloud.State.On) }, header = {
        Spacer(Modifier.height(14.dp))
        AcademyCard(open)
    }) {
        Column(Modifier.verticalScroll(scroll).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
                placeholder = { Text("Search settings") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } })
            val q = query.trim()
            if (q.isNotEmpty()) {
                val matches = index.filter { it.title.contains(q, true) || it.words.contains(q, true) }
                if (matches.isEmpty()) Text("No setting called “$q”", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                else Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).clip(RoundedCornerShape(24.dp))) {
                    matches.forEachIndexed { i, f -> SettingRow(f.icon, f.color, f.title, f.group, divider = i < matches.lastIndex) { f.run() } }
                }
            } else {
                AttentionCard(open)
                Group("Academy") {
                    val inst = AppSettings.defaultInstallments
                    SettingRow(Icons.AutoMirrored.Rounded.MenuBook, academyC, "Courses & fees",
                        "${AppSettings.courseList.size} courses · ${AppSettings.batchList.size} batches · $inst installments" + if (AppSettings.lateFeeOn) " · late fee on" else "") { open(Page.Courses) }
                    val seats = allSeats(rooms, AppSettings.seatCount).size
                    SettingRow(Icons.Rounded.EventSeat, academyC, "Seats & lockers",
                        "${rooms.size} room${if (rooms.size == 1) "" else "s"} · $seats seats · ${AppSettings.lockerCount} lockers", divider = false) { open(Page.Library) }
                }
                Group("Messages") {
                    SettingRow(TelegramPlane, messagesC, "Telegram bot",
                        if (TelegramBot.connected) "@${AppSettings.botName} · ${TelegramBot.linkedCount()} connected" else "Connect the bot to send receipts and reminders",
                        status = if (TelegramBot.connected) ("On" to Tone.Good) else ("Set up" to Tone.Warn)) { open(Page.Telegram) }
                    SettingRow(Icons.Rounded.Sms, messagesC, "Message templates", "Fee, Abhyasika, enquiry, birthday") { open(Page.Messages) }
                    SettingRow(Icons.Rounded.NotificationsActive, messagesC, "Reminders",
                        "Follow up after ${AppSettings.enquiryDays} days · daily at %02d:%02d".format(AppSettings.reminderHour, AppSettings.reminderMinute),
                        status = if (AppSettings.dailyOn) ("On" to Tone.Good) else ("Off" to Tone.Neutral)) { open(Page.Reminders) }
                    SettingRow(Icons.Rounded.Campaign, messagesC, "Broadcast", "Telegram, group, WhatsApp or SMS", divider = false) { onGo(Go.Broadcast, 0) }
                }
                Group("Security") {
                    SettingRow(Icons.Rounded.Fingerprint, securityC, "Unlock with fingerprint", "PIN still works as backup",
                        trailing = { Switch(bio, { bio = it; lock.biometricOn = it }, colors = SwitchDefaults.colors(checkedTrackColor = Brand.Blue600)) }) { bio = !bio; lock.biometricOn = bio }
                    SettingRow(Icons.Rounded.Password, securityC, "Change PIN", "4-digit PIN to open the app", divider = false) { pinDialog = true }
                }
                Group("Data") {
                    SettingRow(Icons.Rounded.CloudUpload, dataC, "Backup & restore", "Drive copy · Excel export · Start fresh",
                        status = when { backupDays < 0 -> ("No backup" to Tone.Warn); backupDays > 7 -> ("Weekly due" to Tone.Warn); else -> ("Up to date" to Tone.Good) }) { open(Page.Backup) }
                    SettingRow(Icons.Rounded.CloudSync, dataC, "Cloud sync & devices", when (cloud.state) {
                        Cloud.State.On -> if (d.list.isEmpty()) cloud.email else "${d.list.size} phone${if (d.list.size == 1) "" else "s"} signed in"
                        Cloud.State.Error -> "Problem: ${cloud.message}"
                        Cloud.State.NotSetUp -> "Not set up in this version"
                        else -> "Sign in with Google to use more phones"
                    }, status = when (cloud.state) {
                        Cloud.State.On -> ("On" to Tone.Good)
                        Cloud.State.Error -> ("Problem" to Tone.Bad)
                        else -> ("Off" to Tone.Neutral)
                    }, divider = false) { open(Page.Cloud) }
                }
                Group("Tools and app") {
                    SettingRow(Icons.Rounded.AccountBalanceWallet, toolsC, "Monthly reports", "Month, year, all time · PDF") { onGo(Go.Money, 0) }
                    SettingRow(Icons.Rounded.AutoAwesome, toolsC, "News & current affairs", "Checks twice a day",
                        status = if (AiRouter.ready()) ("Ready" to Tone.Good) else ("Set up" to Tone.Warn)) { open(Page.News) }
                    SettingRow(Icons.Rounded.SystemUpdate, toolsC, "Updates & about", "Version $version · build $code", divider = false) { open(Page.Updates) }
                }
                Text("Made for ${AppSettings.academyName}\n" + if (cloud.state == Cloud.State.On) "Records are kept on this phone and in your cloud" else "All data is stored only on this phone",
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (pinDialog) ChangePinDialog(lock, onDone = { pinDialog = false; done = it })
    done?.let { msg -> AlertDialog({ done = null }, confirmButton = { TextButton({ done = null }) { Text("OK") } }, text = { Text(msg) }, containerColor = Color.White) }
}

@Composable
private fun ChangePinDialog(lock: LockStore, onDone: (String?) -> Unit) {
    var old by remember { mutableStateOf("") }; var new by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { onDone(null) }, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
        icon = { IconTile(Icons.Rounded.Password, Brand.Violet700, 52.dp) },
        title = { Text("Change PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(old, { if (it.length <= 4 && it.all(Char::isDigit)) old = it }, label = { Text("Current PIN") }, singleLine = true, shape = RoundedCornerShape(16.dp),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                OutlinedTextField(new, { if (it.length <= 4 && it.all(Char::isDigit)) new = it }, label = { Text("New 4-digit PIN") }, singleLine = true, shape = RoundedCornerShape(16.dp),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                if (err.isNotEmpty()) Text(err, color = Brand.Red600, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = new.length == 4, onClick = { if (lock.verify(old)) { lock.setPin(new); onDone("PIN changed.") } else err = "Current PIN is wrong" }) { Text("Change", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ onDone(null) }) { Text("Cancel") } })
}

/** "Changes save as you make them", plus a brief "Saved ✓" each time a value on the screen changes. */
@Composable
private fun AutoSaveNote(trigger: Any?) {
    var show by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(trigger) {
        if (first) first = false else { show = true; kotlinx.coroutines.delay(1800); show = false }
    }
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Changes save as you make them.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        if (show) StatusChip("Saved ✓", Tone.Good, dot = false)
    }
}

// ───────────────────────── Academy ─────────────────────────

@Composable
private fun AcademyPage() {
    var name by remember { mutableStateOf(AppSettings.academyName) }
    var phone by remember { mutableStateOf(AppSettings.academyPhone) }
    var address by remember { mutableStateOf(AppSettings.academyAddress) }
    var prefix by remember { mutableStateOf(AppSettings.receiptPrefix) }
    val dirty = name != AppSettings.academyName || phone != AppSettings.academyPhone || address != AppSettings.academyAddress || prefix != AppSettings.receiptPrefix
    FormCard("Shown on receipts", Icons.Rounded.ReceiptLong) {
        Field(name, { name = it }, "Academy name", Icons.Rounded.Apartment)
        Field(phone, { phone = it }, "Phone", Icons.Rounded.Phone, keyboard = KeyboardType.Phone)
        Field(address, { address = it }, "Address", Icons.Rounded.Place, singleLine = false, minLines = 2)
        Field(prefix, { prefix = it.take(6).uppercase() }, "Receipt number starts with", Icons.Rounded.Tag, supporting = "e.g. $prefix-00012")
    }
    PrimaryButton("Save", {
        AppSettings.academyName = name; AppSettings.academyPhone = phone; AppSettings.academyAddress = address; AppSettings.receiptPrefix = prefix
    }, Modifier.fillMaxWidth(), enabled = dirty)
}

// ───────────────────────── Courses & fees ─────────────────────────

@Composable
private fun CoursesPage(open: (Page) -> Unit) {
    val courses = AppSettings.courseList.size
    val batches = AppSettings.batchList.size
    val inst = AppSettings.defaultInstallments
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SummaryTile("$courses", "Courses", Modifier.weight(1f))
        SummaryTile("$batches", "Batches", Modifier.weight(1f))
        SummaryTile("$inst", "Installments", Modifier.weight(1f))
    }
    FormCard("New admissions", Icons.Rounded.Timeline, Brand.Violet700) {
        Stepper("Default installments for new admissions", inst, 1..12) { AppSettings.defaultInstallments = it }
        Text("A student can have a different plan on their own page.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
    }
    FormCard("Late fee", Icons.Rounded.Gavel, Brand.Red600) {
        SwitchRow("Charge a late fee", "Added to an installment for each day it is late", AppSettings.lateFeeOn) { AppSettings.lateFeeOn = it }
        if (AppSettings.lateFeeOn) {
            Stepper("Per day late", AppSettings.lateFeePerDay, 0..500, " ₹") { AppSettings.lateFeePerDay = it }
            Text("5 days late: ₹${5 * AppSettings.lateFeePerDay} extra per installment.",
                style = MaterialTheme.typography.bodySmall, color = Brand.Slate600)
        }
    }
    FormCard("Lists", Icons.AutoMirrored.Rounded.MenuBook, Brand.Saffron600) {
        OptionRow(Icons.AutoMirrored.Rounded.MenuBook, Brand.Saffron600, "Courses", "$courses · tap to add, rename or remove") { open(Page.CourseList) }
        OptionRow(Icons.Rounded.Schedule, Brand.Teal700, "Batches", "$batches · tap to add, rename or remove") { open(Page.BatchList) }
    }
    Text("Renaming a course or batch does not change students already enrolled.",
        style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, modifier = Modifier.padding(start = 6.dp))
    AutoSaveNote(listOf(inst, AppSettings.lateFeeOn, AppSettings.lateFeePerDay))
}

@Composable
private fun SummaryTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.softCard(RoundedCornerShape(20.dp), 4.dp).padding(12.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = Brand.Ink)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
    }
}

/** Add, rename or remove a course or batch name. Keeps at least one. */
@Composable
private fun NameListPage(noun: String, names: List<String>, save: (List<String>) -> Unit) {
    var edit by remember { mutableStateOf<String?>(null) } // "" = a new one
    var draft by remember { mutableStateOf("") }
    var askDelete by remember { mutableStateOf<String?>(null) }
    FormCard("${noun.replaceFirstChar { it.uppercase() }} list", Icons.Rounded.Category, Brand.Saffron600) {
        names.forEach { n -> OptionRow(Icons.Rounded.Edit, Brand.Blue600, n, null) { draft = n; edit = n } }
        SoftButton("Add $noun", { draft = ""; edit = "" }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
    }
    edit?.let { old ->
        AlertDialog(onDismissRequest = { edit = null }, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
            title = { Text(if (old.isEmpty()) "New $noun" else "Edit $noun") },
            text = { Field(draft, { draft = it }, "Name") },
            confirmButton = { TextButton(enabled = draft.isNotBlank(), onClick = {
                val n = draft.trim()
                val list = if (old.isEmpty()) names + n else names.map { if (it == old) n else it }
                save(list.distinct()); edit = null }) { Text("Save", fontWeight = FontWeight.Bold) } },
            dismissButton = { androidx.compose.foundation.layout.Row {
                if (old.isNotEmpty() && names.size > 1) TextButton({ askDelete = old; edit = null }) { Text("Delete", color = Brand.Red600) }
                TextButton({ edit = null }) { Text("Cancel") }
            } })
    }
    askDelete?.let { n ->
        ConfirmDialog("Delete $n?", "", "Delete", danger = true, onConfirm = { save(names - n); askDelete = null }, onDismiss = { askDelete = null })
    }
}

// ───────────────────────── Messages & reminders ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessagesPage() {
    var open by rememberSaveable { mutableStateOf("") }
    if (open.isNotEmpty()) { TemplateEditor(open) { open = "" }; return }
    val canTest = TelegramBot.connected && AppSettings.botOwnerChat != 0L
    Text("Tap a message to edit it.",
        style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, modifier = Modifier.padding(horizontal = 6.dp))
    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).clip(RoundedCornerShape(24.dp)).background(Color.White)) {
        app.adhyayandesk.Templates.all.forEachIndexed { i, t ->
            if (i > 0) HorizontalDivider(color = Brand.Line)
            TemplateRow(t) { open = t.key }
        }
    }
    if (!canTest) Text("To test on your own Telegram, connect the bot in Settings → Telegram bot and send /owner to it.",
        style = MaterialTheme.typography.bodySmall, color = Brand.Amber700, modifier = Modifier.padding(horizontal = 6.dp))
}

/** One message in the list: its icon, the words it sends, and a switch where the app sends it on its own. */
@Composable
private fun TemplateRow(t: app.adhyayandesk.Templates.Template, onOpen: () -> Unit) {
    val (icon, color) = when (t.key) {
        "fee" -> Icons.Rounded.ReceiptLong to Brand.Saffron600
        "library" -> Icons.Rounded.EventSeat to Brand.Teal700
        "enquiry" -> Icons.Rounded.Forum to Brand.Blue600
        else -> Icons.Rounded.Cake to Brand.Violet700
    }
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(icon, color, 40.dp, filled = true)
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
            Text(app.adhyayandesk.Templates.text(t.key, false), style = MaterialTheme.typography.bodySmall, color = Brand.Slate500,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (t.key == "fee") Switch(AppSettings.tgDue, { AppSettings.tgDue = it }, colors = SwitchDefaults.colors(checkedTrackColor = Brand.Blue600))
        if (t.key == "birthday") Switch(AppSettings.tgBirthday, { AppSettings.tgBirthday = it }, colors = SwitchDefaults.colors(checkedTrackColor = Brand.Blue600))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Brand.Slate300)
    }
}

/** Edit one message. Changes are kept as a draft until Save; a ₹ before {amount} is caught before it can be sent. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateEditor(key: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val t = app.adhyayandesk.Templates.all.first { it.key == key }
    BackHandler { onBack() }
    var marathi by rememberSaveable { mutableStateOf(true) }
    var mr by rememberSaveable(key, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(app.adhyayandesk.Templates.text(key, true))) }
    var en by rememberSaveable(key, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(app.adhyayandesk.Templates.text(key, false))) }
    var msg by remember { mutableStateOf<String?>(null) }
    var askReset by remember { mutableStateOf(false) }
    val dirty = mr.text != app.adhyayandesk.Templates.text(key, true) || en.text != app.adhyayandesk.Templates.text(key, false)
    val cur = if (marathi) mr else en
    val draft = cur.text
    fun setCur(v: TextFieldValue) { if (marathi) mr = v else en = v }
    // a tapped fill-in lands where the cursor is (or replaces the selected words)
    fun insert(f: String) {
        val from = cur.selection.min; val to = cur.selection.max
        setCur(TextFieldValue(cur.text.replaceRange(from, to, f), TextRange(from + f.length)))
    }
    val rupeeBug = Regex("₹\\s*\\{amount\\}").containsMatchIn(draft)
    val canTest = TelegramBot.connected && AppSettings.botOwnerChat != 0L

    Text(t.title, style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
    Text(if (dirty) "Unsaved changes" else "Saved", style = MaterialTheme.typography.labelMedium, color = if (dirty) Brand.Amber700 else Brand.Green700)
    Segmented(listOf("mr" to "मराठी", "en" to "English"), if (marathi) "mr" else "en", { marathi = it == "mr" })
    Text("Tap a fill-in to add it where the cursor is", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        t.fields.split(" ").filter { it.isNotBlank() }.forEach { f ->
            Text(f, Modifier.clip(RoundedCornerShape(50)).background(Brand.Teal700.copy(alpha = 0.10f)).clickable { insert(f) }
                .padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = Brand.Teal700)
        }
    }
    OutlinedTextField(cur, { setCur(it) }, Modifier.fillMaxWidth(), label = { Text(if (marathi) "मराठी" else "English") }, minLines = 4, shape = RoundedCornerShape(16.dp))
    if (rupeeBug) androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Red50).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Don’t type ₹ before {amount}. The app adds ₹ itself, so students would read ₹₹9,000.",
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Brand.Red600)
        SoftButton("Remove ₹", {
            val fixed = draft.replace(Regex("₹\\s*\\{amount\\}"), "{amount}")
            setCur(TextFieldValue(fixed, TextRange(fixed.length)))
        }, color = Brand.Red600)
    }
    Text("Preview · sample student", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
    MessageBubble(draft.replace("{name}", "Rohan").replace("{amount}", "₹9,000").replace("{date}", "22 Nov")
        .replace("{seat}", "14 + locker").replace("{academy}", if (marathi) "विद्याधन अकॅडमी" else AppSettings.academyName)
        .replace("{phone}", AppSettings.academyPhone.ifBlank { "+91 98220 00000" }), marathi)

    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SoftButton("Reset", { askReset = true }, Modifier.weight(1f), color = Brand.Slate600, icon = Icons.Rounded.Refresh)
        PrimaryButton("Save", {
            AppSettings.setTemplate(key, true, mr.text)
            AppSettings.setTemplate(key, false, en.text)
            msg = "Saved. Other phones get this text."
        }, Modifier.weight(1.4f), enabled = dirty && !rupeeBug)
    }
    if (askReset) ConfirmDialog("Reset this message?", "", "Reset", danger = true,
        onConfirm = { mr = TextFieldValue(t.mr); en = TextFieldValue(t.en); askReset = false }, onDismiss = { askReset = false })
    if (canTest) SoftButton("Test on Telegram", {
        scope.launch {
            msg = if (TelegramBot.send(AppSettings.botOwnerChat, app.adhyayandesk.Templates.bot(key, app.adhyayandesk.Templates.sample)))
                "Test sent to your Telegram ✓" else "Could not send the test"
        }
    }, Modifier.fillMaxWidth(), color = Color(0xFF0284C7), icon = Icons.AutoMirrored.Rounded.Send)
    msg?.let { StatusChip(it, if (it.endsWith("✓") || it.startsWith("Saved") || it.startsWith("Reset")) Tone.Good else Tone.Bad) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemindersPage() {
    val ctx = LocalContext.current
    val db = AppDb.get(ctx)
    var timeDialog by remember { mutableStateOf(false) }
    var counts by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    // the same counts the morning notification uses, so this shows what it will say
    LaunchedEffect(Unit) {
        val day = today()
        val now = java.time.LocalDate.now()
        val all = app.adhyayandesk.students.studentsWithFeesNow(db.students()).filter { it.current }
        val enq = db.enquiries().dueCount(day)
        val fees = all.count { it.nextDue != null && it.nextDue <= day }
        val bdays = all.count { app.adhyayandesk.home.isBirthday(it.dob, now) } +
            db.library().allMembers().count { it.active && app.adhyayandesk.home.isBirthday(it.dob, now) }
        val lib = db.library().expiringCount(day + 3)
        counts = listOf("Enquiries to follow up" to enq, "Students with fees due" to fees,
            "Library renewals in 3 days" to lib, "Birthdays" to bdays)
    }
    FormCard("Morning notification", Icons.Rounded.NotificationsActive, Brand.Red600) {
        SwitchRow("Send a morning notification",
            if (AppSettings.dailyOn) "On. One phone notification each morning." else "Off. Nothing is sent in the morning.", AppSettings.dailyOn) { on ->
            AppSettings.dailyOn = on
            if (on) Reminders.schedule(ctx) else Reminders.cancel(ctx)
        }
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brand.Slate50)
            .border(1.dp, Brand.Line, RoundedCornerShape(18.dp))
            .then(if (AppSettings.dailyOn) Modifier.clickable { timeDialog = true } else Modifier)
            .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Every day at", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
                Text("%02d:%02d".format(AppSettings.reminderHour, AppSettings.reminderMinute), style = MaterialTheme.typography.headlineMedium,
                    color = if (AppSettings.dailyOn) Brand.Ink else Brand.Slate400)
            }
            if (AppSettings.dailyOn) PillButton("Change", { timeDialog = true }, Brand.Blue700, Icons.Rounded.Schedule)
        }
    }
    SoftButton("Test now", { androidx.work.WorkManager.getInstance(ctx).enqueue(androidx.work.OneTimeWorkRequestBuilder<app.adhyayandesk.notify.DailyWorker>().build()) }, Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.Send)
    FormCard("What the notification lists today", Icons.Rounded.Notifications, Brand.Violet700) {
        if (counts.isEmpty()) Text("Counting…", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        counts.forEach { (label, n) ->
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Brand.Slate800)
                Text("$n", style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
            }
        }
        Text("A line appears only when its count is above zero.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
    }
    FormCard("Enquiry follow-up", Icons.Rounded.Forum, Brand.Saffron600) {
        Stepper("Follow up a new enquiry after", AppSettings.enquiryDays, 1..14, if (AppSettings.enquiryDays == 1) " day" else " days") { AppSettings.enquiryDays = it }
        Text("The enquiry also shows in the Enquiries tab on its follow-up day.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
    }
    AutoSaveNote(listOf(AppSettings.dailyOn, AppSettings.reminderHour, AppSettings.reminderMinute, AppSettings.enquiryDays))
    if (timeDialog) {
        val st = rememberTimePickerState(AppSettings.reminderHour, AppSettings.reminderMinute, true)
        AlertDialog(onDismissRequest = { timeDialog = false }, containerColor = Color.White, title = { Text("Daily reminder time") }, text = { TimePicker(st) },
            confirmButton = { TextButton({ AppSettings.reminderHour = st.hour; AppSettings.reminderMinute = st.minute; Reminders.schedule(ctx); timeDialog = false }) { Text("Save") } },
            dismissButton = { TextButton({ timeDialog = false }) { Text("Cancel") } })
    }
}

// ───────────────────────── Seats & lockers ─────────────────────────

@Composable
private fun LibraryPage(onGo: (Go, Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rooms by viewModel<LibraryViewModel>().rooms.collectAsStateWithLifecycle()
    FormCard("Rooms", Icons.Rounded.EventSeat, Brand.Teal700) {
        if (rooms.isEmpty()) Stepper("Total seats", AppSettings.seatCount, 1..300) { AppSettings.seatCount = it }
        else rooms.forEach { r ->
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onGo(Go.Seats, 0) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Apartment, null, tint = Brand.Teal700, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(r.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Brand.Ink)
                Text("${allSeats(listOf(r), AppSettings.seatCount).size} seats", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
            }
        }
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Room plan", { onGo(Go.Seats, 0) }, Modifier.weight(1f), icon = Icons.Rounded.EventSeat)
            SoftButton("Members", { onGo(Go.Library, 0) }, Modifier.weight(1f), icon = Icons.Rounded.Person)
        }
    }
    FormCard("Lockers", Icons.Rounded.Lock, Brand.Violet700) {
        Stepper("Number of lockers", AppSettings.lockerCount, 0..300) { AppSettings.lockerCount = it }
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DigitsField("Locker fee / month", AppSettings.lockerFee.toString(), 5, { AppSettings.lockerFee = it.toIntOrNull() ?: 0 }, prefix = "₹ ", modifier = Modifier.weight(1f))
            DigitsField("Key deposit", AppSettings.lockerDeposit.toString(), 5, { AppSettings.lockerDeposit = it.toIntOrNull() ?: 0 }, prefix = "₹ ", modifier = Modifier.weight(1f))
        }
    }
    AutoSaveNote(listOf(AppSettings.seatCount, AppSettings.lockerCount, AppSettings.lockerFee, AppSettings.lockerDeposit))
}

// ───────────────────────── Telegram checklist (shown above the bot screen) ─────────────────────────

/** The setup steps, read from the app's real state. Shown at the top of Telegram bot. */
@Composable
private fun TelegramChecklist() {
    val steps = listOf(
        "Bot connected" to TelegramBot.connected,
        "Students' group linked (send /students there)" to (AppSettings.botStudentsChat != 0L),
        "You are linked as owner (send /owner to the bot)" to (AppSettings.botOwnerChat != 0L),
        "Staff group linked (optional, send /staff there)" to (AppSettings.botStaffChat != 0L),
    )
    FormCard("Setup checklist", Icons.Rounded.Check, Brand.Green600) {
        steps.forEach { (text, done) ->
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(if (done) Brand.Green600 else Color.Transparent)
                    .border(2.dp, if (done) Brand.Green600 else Brand.Amber600, CircleShape), Alignment.Center) {
                    if (done) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Brand.Slate800)
            }
        }
    }
}

// ───────────────────────── Backup & restore ─────────────────────────

@Composable
private fun BackupPage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var fresh by remember { mutableStateOf(false) }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { status = runCatching { backup(ctx, uri) }.fold({ AppSettings.lastBackup = today(); "Backup saved ✓" }, { "Backup failed: ${it.message}" }) }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) restoreUri = uri }
    var csvAsk by remember { mutableStateOf(false) }
    var csvAadhaar by remember { mutableStateOf(false) }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch { status = runCatching { exportCsv(ctx, uri, csvAadhaar) }.fold({ "Students list exported ✓" }, { "Export failed: ${it.message}" }) }
    }

    val days: Long = if (AppSettings.lastBackup == 0L) -1 else today() - AppSettings.lastBackup
    val due = days < 0 || days > 7
    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("LAST BACKUP", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
                Text(when {
                    days < 0 -> "No backup yet"
                    days == 0L -> "Today"
                    days == 1L -> "Yesterday"
                    else -> "$days days ago"
                }, style = MaterialTheme.typography.headlineSmall, color = Brand.Ink)
            }
            StatusChip(if (due) "Weekly due" else "Up to date", if (due) Tone.Warn else Tone.Good)
        }
        Text("Saves all records, photos and settings in one file. Save it to Google Drive every week, and always before changing phones. Choose Drive in the screen that opens.",
            style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        PrimaryButton("Back up now", { backupLauncher.launch("vidyadhan-backup-${java.time.LocalDate.now()}.zip") }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Backup)
    }
    status?.let { StatusChip(it, if (it.contains("fail")) Tone.Bad else Tone.Good) }

    Text("MOVE AND SHARE", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
    OptionRow(Icons.Rounded.SettingsBackupRestore, Brand.Saffron700, "Restore from a backup", "Replaces everything on this phone") { restoreLauncher.launch(arrayOf("*/*")) }
    OptionRow(Icons.Rounded.TableChart, Brand.Green600, "Export students to Excel", "Saves a file Excel can open") { csvAsk = true }

    Text("DANGER ZONE", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = Brand.Red600)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brand.Red50).border(1.dp, Brand.Red100, RoundedCornerShape(22.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Start fresh", style = MaterialTheme.typography.titleSmall, color = Brand.Red600)
        Text("Deletes all students, fees, enquiries, Abhyasika members, rooms, payments, expenses and photos on this phone and in your cloud. Settings stay. Back up first.",
            style = MaterialTheme.typography.bodySmall, color = Brand.Slate600)
        SoftButton("Delete all records…", { fresh = true }, Modifier.fillMaxWidth(), color = Brand.Red600, icon = Icons.Rounded.DeleteForever)
    }

    if (fresh) {
        var typed by remember { mutableStateOf("") }
        val cloudOn = Cloud.state == Cloud.State.On
        AlertDialog(onDismissRequest = { fresh = false }, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
            title = { Text("Delete all records?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("All students, fees, enquiries, Abhyasika members, rooms, payments, expenses and photos are deleted from this phone" +
                        (if (cloudOn) " and from your cloud (and so from your other phones)." else ".") +
                        " Your settings, courses, fees, seat types, PIN and Telegram bot stay. Make a backup first if you may need them.")
                    Field(typed, { typed = it }, "Type DELETE to confirm")
                }
            },
            confirmButton = {
                TextButton(enabled = typed.trim().equals("DELETE", true), onClick = {
                    fresh = false
                    scope.launch { status = runCatching { eraseAll(ctx) }.fold({ "All records deleted. You can start fresh ✓" }, { "Could not delete: ${it.message}" }) }
                }) { Text("Delete everything", color = Brand.Red600, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton({ fresh = false }) { Text("Cancel") } })
    }
    restoreUri?.let { uri ->
        val syncOn = Cloud.state == Cloud.State.On || Cloud.state == Cloud.State.Error
        ConfirmDialog("Restore this backup?",
            "Records, photos and settings on this phone are replaced by the backup, and the app restarts." +
                (if (syncOn) " Cloud sync is on: after the restart, records only in the cloud come back to this phone, records only in the backup are added to the cloud, and where both have a record the cloud's copy is kept. To keep only the backup, sign out of cloud sync first." else ""),
            "Restore", danger = true,
            onConfirm = { scope.launch { runCatching { restore(ctx, uri) }.onFailure { status = "Restore failed: ${it.message}" } }; restoreUri = null },
            onDismiss = { restoreUri = null })
    }
    if (csvAsk) {
        AlertDialog(onDismissRequest = { csvAsk = false }, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
            title = { Text("Export students?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Names, mobiles, courses, fees and join dates go into the file.")
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clickable { csvAadhaar = !csvAadhaar }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(csvAadhaar, { csvAadhaar = it })
                        Text("Include Aadhaar numbers")
                    }
                    Text(if (csvAadhaar) "Aadhaar numbers ARE included. Keep this file safe." else "Aadhaar numbers are left out.",
                        style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                }
            },
            confirmButton = {
                TextButton(onClick = { csvAsk = false; csvLauncher.launch("students-${java.time.LocalDate.now()}.csv") }) {
                    Text("Export", color = Brand.Blue700, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { csvAsk = false }) { Text("Cancel") } })
    }
}

// ───────────────────────── Cloud sync & devices ─────────────────────────

@Composable
private fun CloudPage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = Cloud
    var error by remember { mutableStateOf<String?>(null) }
    var signOut by remember { mutableStateOf(false) }
    /** The first-sync choice: true = use the cloud's records, false = keep this phone's. */
    var pick by remember { mutableStateOf<Boolean?>(null) }
    val st = c.state
    val on = st == Cloud.State.On || st == Cloud.State.Error
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(PrimaryBrush).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(Icons.Rounded.CloudSync, Color.White, 48.dp)
        Text(if (st == Cloud.State.On) "Cloud sync is on" else "Use the app on more phones", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(when {
            on -> "Signed in as ${c.email}. Students, fees, seats, enquiries and expenses are the same on every phone signed in to this account, and safe if a phone is lost." +
                if (c.lastSync > 0) "\nLast sync: " + java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(c.lastSync)) else ""
            st == Cloud.State.NotSetUp -> "This version of the app was made without the academy's Firebase settings. Install the latest version from the update link."
            st == Cloud.State.Working -> c.message.ifBlank { "Working…" }
            else -> "Sign in with the academy's Google account. Your records stay on this phone too, so the app keeps working without internet and syncs when it is back."
        }, style = MaterialTheme.typography.bodyMedium, color = Brand.Blue100)
        when {
            st == Cloud.State.SignedOut -> PrimaryButton("Sign in with Google", { scope.launch { error = c.signIn(ctx) } }, Modifier.fillMaxWidth(), accent = true, icon = Icons.AutoMirrored.Rounded.Login)
            st == Cloud.State.Working -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
            on -> PrimaryButton("Sync now", { Sync.syncNow() }, Modifier.fillMaxWidth(), accent = true, icon = Icons.Rounded.Sync)
            else -> {}
        }
    }
    if (st == Cloud.State.Error) ErrorBox("Sync problem: ${c.message}")
    error?.let { ErrorBox(it) }
    if (st == Cloud.State.Choosing) {
        Text("This phone and your cloud both have records. Which should be kept?", style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
        OptionRow(Icons.Rounded.CloudDownload, Brand.Blue600, "Use the cloud's records", "This phone's records are replaced by the ones in the cloud") { pick = true }
        OptionRow(Icons.Rounded.CloudUpload, Brand.Saffron700, "Keep this phone's records", "The cloud is replaced by this phone's records. Other phones then take them.") { pick = false }
        Text("Tip: make a backup first.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
    }
    if (on) {
        Text("PHONES SIGNED IN", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
        DeviceList()
        OptionRow(Icons.AutoMirrored.Rounded.Logout, Brand.Red600, "Sign out of this phone", "Stops syncing on this phone. Records stay here.") { signOut = true }
        Text("Photos stay on the phone that took them. The Telegram bot and reminders run on the phone where the bot is connected.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
    }
    if (signOut) ConfirmDialog("Sign out of this phone?", "This phone stops syncing. Its records stay here and the app keeps working. Sign in again anytime from Settings.", "Sign out", danger = true,
        onConfirm = { scope.launch { c.signOut(ctx) }; signOut = false }, onDismiss = { signOut = false })
    pick?.let { keepCloud ->
        TypeDeleteDialog(
            title = if (keepCloud) "Use the cloud's records?" else "Keep this phone's records?",
            text = if (keepCloud) "This phone's records are deleted and replaced by the ones in the cloud."
                else "The cloud's records are deleted and replaced by this phone's. Other phones then take them.",
            onConfirm = { pick = null; scope.launch { c.finish(ctx, keepCloud = keepCloud) } },
            onDismiss = { pick = null })
    }
}

/** A replacing action that runs only after the owner types DELETE (same as "Delete all records"). */
@Composable
private fun TypeDeleteDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text)
                Field(typed, { typed = it }, "Type DELETE to confirm")
            }
        },
        confirmButton = {
            TextButton(enabled = typed.trim().equals("DELETE", true), onClick = onConfirm) {
                Text("Replace", color = Brand.Red600, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

private fun ago(t: Long): String {
    if (t == 0L) return "just now"
    val m = (System.currentTimeMillis() - t) / 60_000
    return when {
        m < 2 -> "active now"
        m < 60 -> "active $m min ago"
        m < 60 * 24 -> "active ${m / 60} h ago"
        m < 60 * 48 -> "last seen yesterday"
        else -> "last seen ${m / (60 * 24)} days ago"
    }
}

/** Every phone signed in to the academy's account; the main device can disconnect the others or hand over "main". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceList() {
    val scope = rememberCoroutineScope()
    val d = Devices
    var kick by remember { mutableStateOf<Devices.Device?>(null) }
    var main by remember { mutableStateOf<Devices.Device?>(null) }
    val list = d.list
    val mainName = list.firstOrNull { it.id == d.mainId }?.model
    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(horizontal = 14.dp)) {
        if (list.isEmpty()) Text("Loading…", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
        list.forEachIndexed { i, dev ->
            if (i > 0) HorizontalDivider(color = Brand.Line)
            val isMain = dev.id == d.mainId
            val me = dev.id == d.me
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(if (isMain) Brand.Saffron100 else Brand.Blue100), Alignment.Center) {
                        Icon(if (isMain) Icons.Rounded.Star else Icons.Rounded.Smartphone, null, tint = if (isMain) Brand.Saffron700 else Brand.Blue700)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(dev.model + if (me) " · this phone" else "", style = MaterialTheme.typography.titleSmall, color = Brand.Ink, maxLines = 2)
                        if (isMain) StatusChip("Main device", Tone.Info, dot = false)
                        Text(when {
                            dev.kicked -> "Disconnecting: signs out when it next goes online"
                            else -> (if (me) "active now" else ago(dev.lastSeen)).replaceFirstChar { it.uppercase() } + if (dev.version.isNotBlank()) " · ${dev.version}" else ""
                        }, style = MaterialTheme.typography.bodySmall, color = if (dev.kicked) Brand.Red600 else Brand.Slate500)
                    }
                }
                if (d.isMain && !me) FlowRow(Modifier.padding(start = 54.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (dev.kicked) PillButton("Remove from list", Brand.Slate600) { d.remove(dev.id) }
                    else {
                        PillButton("★ Make main", Brand.Saffron700) { main = dev }
                        PillButton("Disconnect", Brand.Red600) { kick = dev }
                    }
                }
            }
        }
    }
    Text(if (d.isMain) "Only the main device can disconnect other phones. A disconnected phone is signed out the next time it opens or goes online. Its records stay on it, but it stops syncing until someone signs in there again."
        else "Only the main device${mainName?.let { " ($it)" } ?: ""} can disconnect phones or change the main device.",
        style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)

    kick?.let { k -> ConfirmDialog("Disconnect ${k.model}?", "It is signed out the next time it opens or goes online, and stops getting the academy's records.", "Disconnect", danger = true,
        onConfirm = { d.disconnect(k.id); kick = null }, onDismiss = { kick = null }) }
    main?.let { m -> ConfirmDialog("Make ${m.model} the main device?", "Then only that phone can disconnect phones. This phone becomes a normal device.", "Make main",
        onConfirm = { d.makeMain(m.id); main = null }, onDismiss = { main = null }) }
}

// ───────────────────────── Updates & about ─────────────────────────

@Composable
private fun UpdatesPage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val (code, name) = remember { Updater.currentVersion(ctx) }
    var status by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var progress by remember { mutableIntStateOf(-1) }
    var advanced by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 8.dp).background(Color.White).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            LogoBadge(56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Version $name", style = MaterialTheme.typography.titleLarge, color = Brand.Ink)
                Text("Build $code", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
            }
            StatusChip("Installed", Tone.Good)
        }
    }
    info?.let { u ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(AccentBrush).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("New version ${u.versionName}", style = MaterialTheme.typography.titleLarge, color = Color.White)
            if (u.notes.isNotBlank()) Text(u.notes, style = MaterialTheme.typography.bodyMedium, color = Brand.Saffron50)
            if (progress in 0..99) ProgressBar(progress / 100f, color = Color.White, track = Color.White.copy(alpha = 0.25f), height = 8.dp)
            PrimaryButton(if (progress in 0..99) "Downloading $progress%" else "Download and install", {
                scope.launch {
                    progress = 0
                    runCatching { Updater.download(ctx, u) { progress = it } }
                        .onSuccess { progress = 100; Updater.install(ctx, it) }
                        .onFailure { progress = -1; status = "Download failed: ${it.message}" }
                }
            }, Modifier.fillMaxWidth(), enabled = progress !in 0..99, icon = Icons.Rounded.Download)
        }
    }
    if (AppSettings.updateUrl.startsWith("https://")) PrimaryButton("Check for updates", {
        status = "Checking…"; info = null
        scope.launch {
            runCatching { Updater.check(AppSettings.updateUrl) }
                .onSuccess { AppSettings.updateSkipped = 0; AppSettings.updateCheckedOn = today(); if (it.versionCode > code) { info = it; status = null } else status = "You have the latest version ✓" }
                .onFailure { status = "Could not check: ${it.message}" }
        }
    }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh)
    else if (AppSettings.updateCheckedOn > 0) Text("Last checked ${java.time.LocalDate.ofEpochDay(AppSettings.updateCheckedOn).format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))}",
        style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, modifier = Modifier.padding(horizontal = 6.dp))
    status?.let { StatusChip(it, if (it.contains("not") || it.contains("fail")) Tone.Bad else Tone.Info) }

    OptionRow(Icons.Rounded.Link, Brand.Slate600, "Advanced", "Update link") { advanced = !advanced }
    if (advanced) FormCard("Where updates come from", Icons.Rounded.Link) {
        Text("Only if you host the update file yourself.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        Field(AppSettings.updateUrl, { AppSettings.updateUrl = it.trim() }, "Update link", Icons.Rounded.Link, keyboard = KeyboardType.Uri)
    }
    Text("Made for ${AppSettings.academyName}. All data is stored on this phone, and in your cloud when sync is on.",
        style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, modifier = Modifier.padding(start = 6.dp))
}

// ───────────────────────── data helpers ─────────────────────────

/** Settings that belong to this phone only (cloud sign-in and the owner code): never saved in a backup, and a restore keeps this phone's own. */
private val phoneOnlyKeys = setOf("cloudAcademy", "cloudDevice", "cloudLast", "installId", "botOwnerCode", "welcomed")

private suspend fun backup(ctx: Context, dest: Uri) = withContext(Dispatchers.IO) {
    val db = AppDb.get(ctx)
    db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").close()
    val f = ctx.getDatabasePath(AppDb.dbFileName())
    val settings = java.util.Properties()
    ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).all.forEach { (k, v) -> if (k !in phoneOnlyKeys && v is String) settings.setProperty(k, v) }
    ctx.contentResolver.openOutputStream(dest)!!.use { raw ->
        java.util.zip.ZipOutputStream(raw).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("academy.db")); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("settings.properties")); settings.store(java.io.OutputStreamWriter(zip, Charsets.UTF_8), null); zip.closeEntry()
            app.adhyayandesk.ui.Photos.dir(ctx).listFiles()?.forEach { p ->
                zip.putNextEntry(java.util.zip.ZipEntry("photos/${p.name}")); p.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
        }
    }
}

/** Deletes every record (children first) and the photos; settings stay. With cloud sync on, the deletions go to the cloud too. */
private suspend fun eraseAll(ctx: Context) = withContext(Dispatchers.IO) {
    val db = AppDb.get(ctx)
    db.runInTransaction(Runnable {
        listOf("Installment", "StudentPayment", "LibraryPayment", "Note", "LibraryMember", "Student", "Enquiry", "Expense", "LibraryRoom", "MemberPlan", "KhataEntry")
            .forEach { db.openHelper.writableDatabase.execSQL("DELETE FROM `$it`") }
    })
    app.adhyayandesk.ui.Photos.dir(ctx).listFiles()?.forEach { it.delete() }
    app.adhyayandesk.data.Ids.forget()
    withContext(Dispatchers.Main) { AppSettings.forgetPeople() }
}

/** Accepts the new .zip backups (records + photos) and older .db backups. */
private suspend fun restore(ctx: Context, src: Uri) = withContext(Dispatchers.IO) {
    val tmp = File(ctx.cacheDir, "restore.bin")
    ctx.contentResolver.openInputStream(src)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
    val head = tmp.inputStream().use { s -> ByteArray(15).also { s.read(it) } }
    val dbTmp = File(ctx.cacheDir, "restore.db")
    val photosTmp = File(ctx.cacheDir, "restore-photos").apply { deleteRecursively(); mkdirs() }
    val settingsTmp = File(ctx.cacheDir, "restore-settings.properties").apply { delete() }
    if (head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
        java.util.zip.ZipInputStream(tmp.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name.substringAfterLast('/')
                if (e.name == "academy.db") dbTmp.outputStream().use { zip.copyTo(it) }
                else if (e.name == "settings.properties") settingsTmp.outputStream().use { zip.copyTo(it) }
                else if (e.name.startsWith("photos/") && name.isNotBlank() && !name.contains("..")) File(photosTmp, name).outputStream().use { zip.copyTo(it) }
            }
        }
    } else tmp.copyTo(dbTmp, overwrite = true)
    // read the settings now, so a damaged settings file stops the restore before any record is changed (older backups have none)
    val incoming: java.util.Properties? = if (settingsTmp.exists()) java.util.Properties().also { p -> settingsTmp.reader(Charsets.UTF_8).use { p.load(it) } } else null
    val dbHead = dbTmp.takeIf { it.exists() }?.inputStream()?.use { s -> ByteArray(15).also { s.read(it) } }
    require(dbHead != null && String(dbHead) == "SQLite format 3") { "That file is not a backup from this app" }
    // a backup from a newer app build cannot be opened by this one: refuse it before this phone's records are touched
    val schema = android.database.sqlite.SQLiteDatabase.openDatabase(dbTmp.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { it.version }
    require(schema <= APP_DB_VERSION) { "This backup was made by a newer version of the app. Update the app, then restore it." }
    // copy beside the live database and check the copy; only then replace the live file
    val f = ctx.getDatabasePath(AppDb.dbFileName())
    val staged = File(f.parentFile, "academy.restore.db")
    staged.delete()
    dbTmp.copyTo(staged, overwrite = true)
    val okCopy = android.database.sqlite.SQLiteDatabase.openDatabase(staged.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { d ->
        d.version == schema && d.rawQuery("PRAGMA quick_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
    }
    require(okCopy) { "This backup is damaged and was not restored" }
    AppDb.closeForRestore()
    // the cloud's record of what was in step is for the old records: forget it, so the next sync cannot delete cloud rows
    Sync.stop(); Sync.forgetState(ctx)
    File(f.path + "-wal").delete(); File(f.path + "-shm").delete()
    require(staged.renameTo(f)) { "Could not put the backup in place. Your records were not changed." }
    photosTmp.listFiles()?.forEach { it.copyTo(File(app.adhyayandesk.ui.Photos.dir(ctx), it.name), overwrite = true) }
    // settings: this backup's values replace this phone's, except the phone-only ones; the restart reads them
    incoming?.let { inc ->
        val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val e = sp.edit()
        sp.all.keys.filter { it !in phoneOnlyKeys }.forEach { e.remove(it) }
        inc.stringPropertyNames().filter { it !in phoneOnlyKeys }.forEach { e.putString(it, inc.getProperty(it)) }
        e.commit()
    }
    tmp.delete(); dbTmp.delete(); settingsTmp.delete(); photosTmp.deleteRecursively()
    val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    ctx.startActivity(i)
    Runtime.getRuntime().exit(0)
}

/** Students as a spreadsheet. Aadhaar numbers only when the owner chose to include them. */
private suspend fun exportCsv(ctx: Context, dest: Uri, withAadhaar: Boolean) = withContext(Dispatchers.IO) {
    fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    val db = AppDb.get(ctx)
    val sb = StringBuilder("﻿Name,Mobile${if (withAadhaar) ",Aadhaar" else ""},Course,Total fee,Joined\n")
    db.students().allStudents().forEach { sb.append("${q(it.name)},${it.mobile},${if (withAadhaar) "${it.aadhaar}," else ""}${q(it.course)},${it.totalFee},${it.joinedOn.asDate()}\n") }
    ctx.contentResolver.openOutputStream(dest)!!.use { it.write(sb.toString().toByteArray()) }
}

@Composable
private fun PillButton(text: String, color: Color, onClick: () -> Unit) =
    Text(text, Modifier.clip(RoundedCornerShape(50)).border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(50)).clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, softWrap = false)
