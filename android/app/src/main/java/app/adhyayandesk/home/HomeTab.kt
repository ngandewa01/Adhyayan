package app.adhyayandesk.home

import app.adhyayandesk.library.pendingOf
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.adhyayandesk.AppSettings
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.data.LibraryMember
import app.adhyayandesk.data.LibraryPayment
import app.adhyayandesk.data.StudentPayment
import app.adhyayandesk.data.StudentWithFees
import app.adhyayandesk.library.ENDING_DAYS
import app.adhyayandesk.library.allSeats
import app.adhyayandesk.library.renewedTill
import app.adhyayandesk.library.libraryReminder
import app.adhyayandesk.library.telegramKeyOf
import app.adhyayandesk.library.LEGROOM_KIND
import app.adhyayandesk.students.*
import app.adhyayandesk.ui.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Where a dashboard shortcut should take the owner. */
enum class Go {
    Students, NewStudent, Student, Enquiries, NewEnquiry, Enquiry, Library, NewMember, Member, Money, NewExpense, Settings, Backup, Search, Broadcast,
    Seats, MemberDues, MemberEnding, Khata,
}

fun isBirthday(dob: Long?, day: LocalDate): Boolean = dob != null && LocalDate.ofEpochDay(dob).let { it.month == day.month && it.dayOfMonth == day.dayOfMonth }

fun birthdayWish(name: String) = app.adhyayandesk.Templates.fill("birthday", true, mapOf("name" to name.substringBefore(' ')))

internal data class Bday(val name: String, val mobile: String, val what: String, val photo: String, val key: String = "")

/** One line of "Recent transactions": money in (payment) or out (expense, deposit returned). */
private data class Txn(val title: String, val subtitle: String, val amount: Long, val income: Boolean, val day: Long, val mode: String, val go: Go? = null, val id: Long = 0)

@Composable
fun HomeTab(onGo: (Go, Long) -> Unit) {
    var newsOpen by rememberSaveable { mutableStateOf<String?>(null) }
    var logOpen by rememberSaveable { mutableStateOf(false) } // Sent messages, opened from the Due today sheet
    val news = newsOpen
    if (logOpen) app.adhyayandesk.telegram.SentLogScreen { logOpen = false }
    else if (news != null) app.adhyayandesk.ai.NewsPage(news) { newsOpen = null }
    else HomeDashboard(onGo, { newsOpen = it }, { logOpen = true })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeDashboard(onGo: (Go, Long) -> Unit, onNews: (String) -> Unit, onLog: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = AppDb.get(ctx)
    val now = LocalDate.now()
    val t = today()
    val monthStart = now.withDayOfMonth(1).toEpochDay()
    val monthEnd = now.withDayOfMonth(now.lengthOfMonth()).toEpochDay()
    val month = now.format(DateTimeFormatter.ofPattern("MMMM"))
    val allStudents by remember { studentsWithFees(db.students()) }.collectAsStateWithLifecycle(emptyList())
    val students = allStudents.filter { it.current }
    val enquiries by db.enquiries().all().collectAsStateWithLifecycle(emptyList())
    val khataEntries by db.khata().all().collectAsStateWithLifecycle(emptyList())
    val khataPending = remember(khataEntries) { app.adhyayandesk.khata.Khata.people(khataEntries).filter { it.pending } }
    val members by db.library().members().collectAsStateWithLifecycle(emptyList())
    val rooms by db.library().rooms().collectAsStateWithLifecycle(emptyList())
    val expenses by db.expenses().all().collectAsStateWithLifecycle(emptyList())
    val feesToday by remember(t) { db.students().paidBetween(t, t) }.collectAsStateWithLifecycle(0L)
    val libToday by remember(t) { db.library().collectedBetween(t, t) }.collectAsStateWithLifecycle(0L)
    val feesMonth by remember(monthStart) { db.students().paidBetween(monthStart, monthEnd) }.collectAsStateWithLifecycle(0L)
    val libMonth by remember(monthStart) { db.library().collectedBetween(monthStart, monthEnd) }.collectAsStateWithLifecycle(0L)
    val recentFees by db.students().recentPaid().collectAsStateWithLifecycle(emptyList())
    val recentLib by db.library().recentPayments().collectAsStateWithLifecycle(emptyList())
    var period by rememberSaveable { mutableStateOf("today") }
    var showCollect by remember { mutableStateOf(false) }
    var showRecord by remember { mutableStateOf(false) }
    var showReminders by remember { mutableStateOf(false) }
    val sentLog by app.adhyayandesk.telegram.SentLog.items.collectAsStateWithLifecycle()
    // when a reminder already went to this person today (a time like "9:00 am"), so it is not sent by hand again
    fun sentAtOf(key: String?): String? = key?.let { k -> sentLog.firstOrNull { it.ok && it.key == k && app.adhyayandesk.telegram.SentLog.isToday(it.at) && it.kind != "Birthday" && it.kind != "Receipt" } }
        ?.let { app.adhyayandesk.telegram.SentLog.timeOf(it.at) }
    var tgDraft by remember { mutableStateOf<Triple<String, String, String>?>(null) } // Telegram key, "To ..." line, message
    var showBirthdays by remember { mutableStateOf(false) }
    var wishFor by remember { mutableStateOf<Bday?>(null) }
    var arranging by remember { mutableStateOf(false) }

    val active = members.filter { it.active }
    val seats = allSeats(rooms, AppSettings.seatCount)
    val occupied = seats.count { n -> active.any { it.seatNo == n } }
    val openEnq = enquiries.filter { it.status == "NEW" || it.status == "CONTACTED" }
    val callsToday = openEnq.count { it.followUpOn <= t }

    // ── money ──
    val khataMonth = khataEntries.filter { it.kind == "PAYMENT" && it.date in monthStart..monthEnd }.sumOf { it.credit }
    val income = feesMonth + libMonth + khataMonth
    val spent = expenses.filter { it.spentOn in monthStart..monthEnd }.sumOf { it.amount }
    val studentPending = students.sumOf { (it.totalFee - it.paid).coerceAtLeast(0) }
    val libraryPending = active.sumOf { pendingOf(it, t) }
    val pending = studentPending + libraryPending
    val khataToday = khataEntries.filter { it.kind == "PAYMENT" && it.date == t }.sumOf { it.credit }
    val collectedToday = feesToday + libToday + khataToday
    val spentToday = expenses.filter { it.spentOn == t }.sumOf { it.amount }
    // course fees due up to today (not later installments), and who owes them
    val studentDueNow = students.sumOf { it.dueNow }
    val dueNowCount = students.count { it.dueNow > 0 }
    val libDueMembers = active.count { pendingOf(it, t) > 0 }
    val later = (studentPending - studentDueNow).coerceAtLeast(0)
    val depositsHeld = members.filter { it.depositPaid && it.depositReturnedOn == null }.sumOf { it.deposit }

    // ── reminders (behind the bell) ──
    val feesDue = students.count { it.nextDue != null && it.nextDue <= t }
    val libDue = active.count { it.validTill <= t || pendingOf(it, t) > 0 }
    val ending = active.count { it.validTill in t..(t + ENDING_DAYS) }
    val tgOf = allStudents.associate { it.id to it.telegram }
    val birthdays = students.filter { isBirthday(it.dob, now) }.map { Bday(it.name, it.mobile, "Student · ${it.course}${if (it.batch.isNotBlank()) " ${it.batch}" else ""}", it.photo, "s${it.id}") } +
        active.filter { isBirthday(it.dob, now) && (it.studentId == null || students.none { s -> s.id == it.studentId && isBirthday(s.dob, now) }) }
            .map { Bday(it.name, it.mobile, "Abhyasika · seat ${it.seatNo}", it.photo, it.studentId?.let { id -> "s$id" } ?: "m${it.id}") }
    val alerts = feesDue + libDue + callsToday + birthdays.size

    val txns = (recentFees + recentLib).map {
        val label = when (it.kind) { "STUDENT_FEE" -> "Course fee"; "FEE" -> "Abhyasika fee"; "BALANCE" -> "Abhyasika balance"; "DEPOSIT" -> "Deposit"; "REGISTRATION" -> "Registration"; else -> "Deposit returned" }
        Txn(it.name, if (it.detail.isBlank()) label else "$label · ${it.detail}", it.amount, it.kind != "DEPOSIT_RETURN", it.paidOn, it.mode,
            if (it.kind == "STUDENT_FEE") Go.Student else Go.Member, it.ownerId)
    } + expenses.take(5).map { Txn(it.category, it.note.ifBlank { "Expense" }, it.amount, false, it.spentOn, "", Go.Money) }
    val recent = txns.sortedByDescending { it.day }.take(4)

    // ── the cards below the quick actions (long-press to move or hide them) ──
    val titles = linkedMapOf("acad" to "Academy batches", "lib" to "Abhyasika", "txn" to "Recent transactions")
    val order = (AppSettings.homeOrder.filter { it in titles } + titles.keys).distinct()
    val hidden = AppSettings.homeHidden

    val acadCard: @Composable () -> Unit = {
        SectionCard("Academy batches", "", Icons.Rounded.School, Brand.Blue700, "Students",
            onLink = { onGo(Go.Students, 0) }) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Column3("${students.size}", "Enrolled", "${allStudents.size - students.size} former",
                    Brand.Ink, Brand.Green50, Brand.Green700, Modifier.weight(1f)) { onGo(Go.Students, 0) }
                VerticalDivider(Modifier.padding(vertical = 6.dp), color = Brand.Line)
                Column3(rupees(studentDueNow), "Fees due", "$dueNowCount student${if (dueNowCount == 1) "" else "s"}", Brand.Saffron500, Brand.Saffron100, Brand.Saffron600, Modifier.weight(1f)) {
                    app.adhyayandesk.students.Handoff.studentFilter = "Fees due"; onGo(Go.Students, 0)
                }
                VerticalDivider(Modifier.padding(vertical = 6.dp), color = Brand.Line)
                Column3("${openEnq.size}", "Enquiries", "$callsToday due today", Brand.Blue700, Brand.Sky50, Brand.Sky700, Modifier.weight(1f)) { onGo(Go.Enquiries, 0) }
            }
        }
    }
    val libCard: @Composable () -> Unit = {
        val legroom = seats.count { AppSettings.seatKind(it) == LEGROOM_KIND }
        SectionCard("Abhyasika (Library)", "", Icons.Rounded.EventSeat, Brand.Green600, "Floor plan",
            onLink = { onGo(Go.Seats, 0) }) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Slate50).border(1.dp, Brand.Line, RoundedCornerShape(14.dp)).padding(vertical = 8.dp)) {
                Mini("${seats.size - occupied}", "Free seats", Brand.Green600, Modifier.weight(1f)) { onGo(Go.Seats, 0) }
                Mini("$occupied/${seats.size}", "Occupied", Brand.Ink, Modifier.weight(1f)) { onGo(Go.Library, 0) }
                Mini("${active.count { it.hasLocker }}/${AppSettings.lockerCount}", "Lockers", Brand.Violet700, Modifier.weight(1f)) { onGo(Go.Library, 0) }
                Mini("$ending", "Ending soon", Brand.Saffron500, Modifier.weight(1f)) { onGo(Go.MemberEnding, 0) }
            }
        }
    }
    val txnCard: @Composable () -> Unit = {
        SectionCard("Recent transactions", "$month ${now.year}", Icons.Rounded.AccountBalanceWallet, Brand.Slate800, "Money", onLink = { onGo(Go.Money, 0) }) {
            if (recent.isEmpty()) Text("No payments or expenses yet", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
            recent.forEachIndexed { i, x ->
                if (i > 0) HorizontalDivider(color = Brand.Line)
                Row(Modifier.fillMaxWidth().clickable(enabled = x.go != null) { x.go?.let { onGo(it, x.id) } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(if (x.income) Brand.Green50 else Brand.Red50), Alignment.Center) {
                        Icon(if (x.income) Icons.Rounded.Payments else Icons.Rounded.ReceiptLong, null,
                            tint = if (x.income) Brand.Green700 else Brand.Red600, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(x.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${x.subtitle} · ${relativeDay(x.day)}", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text((if (x.income) "+ " else "− ") + rupees(x.amount), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = if (x.income) Brand.Green600 else Brand.Red600, maxLines = 1, softWrap = false)
                        if (x.mode.isNotBlank()) Text(x.mode, Modifier.clip(RoundedCornerShape(50)).background(Brand.Slate50).padding(horizontal = 7.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall, color = Brand.Slate600)
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Brand.Bg).verticalScroll(rememberScrollState())) {
        // ── header with the financial pulse ──
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).heroBackground().statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoBadge(40.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(AppSettings.academyName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Abhyasika Kendra · ${now.format(DateTimeFormatter.ofPattern("EEE, d MMM"))}", style = MaterialTheme.typography.labelMedium, color = Brand.Blue100.copy(alpha = 0.85f), maxLines = 1)
                }
                GlassIconButton(Icons.Rounded.Search, "Search", { onGo(Go.Search, 0) })
                Spacer(Modifier.width(8.dp))
                Box {
                    GlassIconButton(Icons.Rounded.Notifications, "Reminders", { showReminders = true })
                    if (alerts > 0) Text(if (alerts > 99) "99+" else "$alerts", Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).clip(CircleShape)
                        .background(Brand.Saffron500).padding(horizontal = 5.dp), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(18.dp)).padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.25f)).padding(2.dp)) {
                        PeriodChip("Today", period == "today") { period = "today" }
                        PeriodChip(month, period == "month") { period = "month" }
                    }
                    // Sent messages: what the bot and you sent, and when (a plain plane, no number)
                    GlassIconButton(TelegramPlane, "Sent messages", onLog)
                }
                // everything in this card follows the switch: collected, spent and profit for today or for the month
                val isToday = period == "today"
                val per = if (isToday) "TODAY" else "IN ${month.uppercase()}"
                val inAmt = if (isToday) collectedToday else income
                val outAmt = if (isToday) spentToday else spent
                val profit = inAmt - outAmt
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().clickable { onGo(Go.Money, 0) }) {
                    Text("COLLECTED $per", style = MaterialTheme.typography.labelSmall, color = Brand.Blue100.copy(alpha = 0.8f))
                    Text(rupees(inAmt), style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold), color = Color.White, maxLines = 1)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeroBox("SPENT $per", rupees(outAmt), Color.White, Modifier.weight(1f))
                    HeroBox(if (profit >= 0) "PROFIT $per" else "LOSS $per", rupees(kotlin.math.abs(profit)),
                        if (profit >= 0) Brand.Mint300 else Brand.Rose300, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                // academy and Abhyasika are kept apart: they are different students and are never added into one figure
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Gold200.copy(alpha = 0.14f))
                    .border(1.dp, Brand.Gold200.copy(alpha = 0.25f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    if (pending == 0L) Text("Nothing to collect ✓", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Gold200)
                    else {
                        Text("DUE NOW", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White.copy(alpha = 0.75f))
                        if (studentPending > 0) Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text("Academy", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                Text("$dueNowCount student${if (dueNowCount == 1) "" else "s"} · ${rupees(studentPending)} left in plans", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                            }
                            Text(rupees(studentDueNow), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Gold200, maxLines = 1, softWrap = false)
                        }
                        if (studentPending > 0 && libraryPending > 0) HorizontalDivider(Modifier.padding(top = 10.dp), color = Color.White.copy(alpha = 0.25f))
                        if (libraryPending > 0) Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text("Abhyasika", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                Text("$libDueMembers due", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                            }
                            Text(rupees(libraryPending), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Gold200, maxLines = 1, softWrap = false)
                        }
                    }
                }
                if (depositsHeld > 0) Text("Deposits held ${rupees(depositsHeld)} (to be returned)", Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.labelSmall, color = Brand.Blue100.copy(alpha = 0.85f))
            }
        }

        Column(Modifier.offset(y = (-14).dp).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (khataPending.isNotEmpty()) ListCard(onClick = { onGo(Go.Khata, 0) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.MenuBook, Brand.Saffron600, 44.dp, filled = true)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Old book", style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                        Text("${khataPending.size} people to confirm for Students",
                            style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Brand.Slate300)
                }
            }

            // birthday strip (× hides it for today)
            if (birthdays.isNotEmpty() && AppSettings.birthdayHiddenOn != t) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Brush.horizontalGradient(listOf(Brand.Saffron50, Brand.Amber50))).border(1.dp, Brand.Saffron500.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(Brand.Saffron500), Alignment.Center) { Icon(Icons.Rounded.Cake, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (birthdays.size == 1) "TODAY'S BIRTHDAY" else "${birthdays.size} BIRTHDAYS TODAY", style = MaterialTheme.typography.labelSmall, color = Brand.Saffron600)
                    Text(if (birthdays.size == 1) birthdays[0].name
                        else birthdays.take(2).joinToString(", ") { it.name.substringBefore(' ') } + if (birthdays.size > 2) " +${birthdays.size - 2}" else "",
                        style = MaterialTheme.typography.titleSmall, color = Brand.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Marathi wish ready", style = MaterialTheme.typography.labelSmall, color = Brand.Slate500, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PillButton(if (birthdays.size == 1) "Wish" else "See all", {
                    if (birthdays.size == 1) wishFor = birthdays[0] else showBirthdays = true
                }, Brand.Saffron500, Icons.AutoMirrored.Rounded.Send)
                Box(Modifier.size(32.dp).clip(CircleShape).clickable { AppSettings.birthdayHiddenOn = t }, Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Hide birthdays for today", tint = Brand.Slate400, modifier = Modifier.size(18.dp))
                }
            }

            // four quick actions (instead of a floating + button)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Quick("Payment", Icons.Rounded.CurrencyRupee, Brand.Green600, Brand.Green50, Modifier.weight(1f)) { showRecord = true }
                Quick("Admit", Icons.Rounded.PersonAdd, Brand.Blue700, Brand.Blue100, Modifier.weight(1f)) { onGo(Go.NewStudent, 0) }
                Quick("Enquiry", Icons.Rounded.AddComment, Brand.Saffron500, Brand.Saffron100, Modifier.weight(1f)) { onGo(Go.NewEnquiry, 0) }
                Quick("Expense", Icons.Rounded.ReceiptLong, Brand.Red600, Brand.Red50, Modifier.weight(1f)) { onGo(Go.NewExpense, 0) }
            }

            app.adhyayandesk.ai.NewsCard { onNews(it) }

            if (!arranging) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PillButton("Customise", { arranging = true }, Brand.Slate600, Icons.Rounded.Edit)
            }
            Column(Modifier.longPress { arranging = true }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (arranging) Row(Modifier.fillMaxWidth().softCard(RoundedCornerShape(18.dp), 4.dp).padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Arrange your dashboard", style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                        Text("Move cards with ↑ ↓. The eye hides a card.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    }
                    PillButton("Done", { arranging = false }, Brand.Blue700, Icons.Rounded.Check)
                }
                order.filter { it !in hidden }.forEach { key ->
                    Arrangeable(arranging, titles.getValue(key),
                        onMove = { d ->
                            val o = order.toMutableList(); val i = o.indexOf(key)
                            var j = i + d
                            while (j in o.indices && o[j] in hidden) j += d
                            if (j in o.indices) { o.removeAt(i); o.add(j, key); AppSettings.homeOrder = o }
                        },
                        onHide = { AppSettings.homeHidden = hidden + key }) {
                        when (key) { "acad" -> acadCard(); "lib" -> libCard(); else -> txnCard() }
                    }
                }
                if (arranging && hidden.isNotEmpty()) Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(18.dp), 4.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hidden cards", style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                    order.filter { it in hidden }.forEach { key ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(titles.getValue(key), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Brand.Slate600)
                            PillButton("Show", { AppSettings.homeHidden = hidden - key }, Brand.Blue700, Icons.Rounded.Visibility)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    wishFor?.let { WishSheet(it) { wishFor = null } }
    if (showRecord) RecordAnySheet(students, active, t, onMember = { onGo(Go.Member, it) }) { showRecord = false }
    if (showCollect) QuickCollectSheet(students.filter { it.nextDue != null && it.totalFee > it.paid }.sortedBy { it.nextDue },
        active.filter { it.validTill <= t + ENDING_DAYS || pendingOf(it, t) > 0 }.sortedBy { it.validTill }, t, onStudent = { onGo(Go.Student, it) }, onMember = { onGo(Go.Member, it) }) { showCollect = false }

    // the Telegram button on a reminder row opens the message first; it is sent only from there
    tgDraft?.let { (key, to, text) -> TelegramPreviewSheet(to, text, { tgSend(scope, ctx, key, it) }, { tgDraft = null }) }
    if (showReminders) ModalBottomSheet({ showReminders = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetTitle("Due today", if (app.adhyayandesk.telegram.TelegramBot.connected)
                "Due reminders and birthday wishes go out by the bot at ${"%02d:%02d".format(AppSettings.reminderHour, AppSettings.reminderMinute)}" else "Everything that needs you today")
            val sentTodayN = sentLog.count { it.ok && app.adhyayandesk.telegram.SentLog.isToday(it.at) }
            val failedTodayN = sentLog.count { !it.ok && app.adhyayandesk.telegram.SentLog.isToday(it.at) }
            if (sentTodayN + failedTodayN > 0) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.Blue50).border(1.dp, Brand.Blue100, RoundedCornerShape(16.dp))
                .clickable { showReminders = false; onLog() }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Brand.Telegram.copy(alpha = 0.14f)), Alignment.Center) { TelegramGlyph(Modifier.size(18.dp)) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("$sentTodayN sent by the bot today", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink)
                    if (failedTodayN > 0) Text("$failedTodayN failed", style = MaterialTheme.typography.labelMedium, color = Brand.Red600)
                }
                Text("View log ›", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Brand.Blue700)
            }
            if (birthdays.isNotEmpty()) OptionRow(Icons.Rounded.Cake, Brand.Saffron500, "${birthdays.size} birthday${if (birthdays.size == 1) "" else "s"} today") { showReminders = false; showBirthdays = true }
            if (alerts == 0) Text("Nothing needs you today ✓", style = MaterialTheme.typography.bodyLarge, color = Brand.Slate500)
            // three tabs: enquiries, academy fees, Abhyasika fees
            val dueStudents = students.filter { it.nextDue != null && it.nextDue <= t }.sortedBy { it.nextDue }
            val dueMembers = active.filter { it.validTill <= t || pendingOf(it, t) > 0 }.sortedBy { it.validTill }
            val enqList = openEnq.sortedBy { it.followUpOn }
            var tab by rememberSaveable { mutableStateOf("enq") }
            var showAllAcad by remember { mutableStateOf(false) }
            var showAllLib by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("enq" to "Enquiries ${enqList.size}", "acad" to "Academy ${dueStudents.size}", "lib" to "Abhyasika ${dueMembers.size}").forEach { (k, l) ->
                    val on = tab == k
                    Text(l, Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Brand.Blue700 else Color.White)
                        .border(1.dp, if (on) Brand.Blue700 else Brand.Line, RoundedCornerShape(50)).clickable { tab = k }.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else Brand.Slate600, textAlign = TextAlign.Center, maxLines = 1)
                }
            }
            when (tab) {
                "enq" -> {
                    if (enqList.isEmpty()) Text("No enquiries to follow up ✓", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500, modifier = Modifier.padding(top = 6.dp))
                    enqList.take(8).forEach { e ->
                        ReminderPerson(e.name, (if (e.followUpOn <= t) "Follow up today" else "Follow up ${relativeDay(e.followUpOn)}") + if (e.source.isNotBlank()) " · ${e.source}" else "",
                            e.followUpOn <= t, onOpen = { showReminders = false; onGo(Go.Enquiries, 0) },
                            onRemind = { Contact.whatsapp(ctx, e.mobile, "Hello ${e.name}, this is ${AppSettings.academyName} following up on your enquiry. Please call us when convenient.") })
                    }
                }
                "acad" -> {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Fees due now", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
                        Text("Quick collect ›", Modifier.clickable { showReminders = false; showCollect = true }.padding(4.dp), style = MaterialTheme.typography.labelLarge, color = Brand.Blue700)
                    }
                    if (dueStudents.isEmpty()) Text("No academy fees due ✓", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                    (if (showAllAcad) dueStudents else dueStudents.take(5)).forEach { s ->
                        val due = s.nextDue ?: t
                        val tgKey = if (app.adhyayandesk.telegram.TelegramBot.isLinked("s${s.id}")) "s${s.id}" else null
                        ReminderPerson(s.name, "${if (due < t) "Overdue" else "Due"} ${shortDate(due)} · ${rupees(s.nextDueAmount)}", due < t,
                            onOpen = { showReminders = false; onGo(Go.Student, s.id) },
                            onRemind = { Contact.whatsapp(ctx, s.mobile, feeMessage(true, s.name, s.nextDueAmount, due, AppSettings.academyName)) },
                            telegramKey = tgKey,
                            sentAt = sentAtOf("s${s.id}"),
                            onTelegram = { tgDraft = Triple("s${s.id}", "To ${s.name} · +91 ${s.mobile}", feeMessage(true, s.name, s.nextDueAmount, due, AppSettings.academyName)) })
                    }
                    if (dueStudents.size > 5) TextButton(onClick = { showAllAcad = !showAllAcad }) { Text(if (showAllAcad) "Show less" else "Show all ${dueStudents.size}") }
                }
                else -> {
                    if (dueMembers.isEmpty()) Text("No Abhyasika fees due ✓", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                    (if (showAllLib) dueMembers else dueMembers.take(5)).forEach { m ->
                        val tgKey = telegramKeyOf(m)
                        ReminderPerson("${m.name} · Seat ${m.seatNo}", if (m.validTill < t) "Renewal overdue since ${shortDate(m.validTill)}" else if (m.validTill <= t) "Renewal due today" else "Pending ${rupees(pendingOf(m, t))}", m.validTill < t,
                            onOpen = { showReminders = false; onGo(Go.Member, m.id) },
                            onRemind = { Contact.whatsapp(ctx, m.mobile, libraryReminder(m, t)) },
                            telegramKey = tgKey,
                            sentAt = sentAtOf(tgKey),
                            onTelegram = { tgDraft = Triple(tgKey ?: "m${m.id}", "To ${m.name} · Seat ${m.seatNo} · +91 ${m.mobile}", libraryReminder(m, t)) })
                    }
                    if (dueMembers.size > 5) TextButton(onClick = { showAllLib = !showAllLib }) { Text(if (showAllLib) "Show less" else "Show all ${dueMembers.size}") }
                }
            }
        }
    }
    if (showBirthdays) ModalBottomSheet({ showBirthdays = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        val wished = remember { mutableStateListOf<String>() }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetTitle("${birthdays.size} birthday${if (birthdays.size == 1) "" else "s"} today 🎂", "Tap Wish: WhatsApp opens with the message. Come back and wish the next one.")
            birthdays.forEach { b ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(b.name, 42.dp, photo = b.photo); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(b.name, style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                        Text(b.what, style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    }
                    PillButton(if (b.mobile in wished) "✓ Wished" else "Wish", { wished += b.mobile; showBirthdays = false; wishFor = b },
                        if (b.mobile in wished) Brand.Slate400 else Brand.Saffron500)
                }
            }
        }
    }
}

@Composable
private fun PeriodChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(text, Modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) Color.White else Color.Transparent).clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = if (selected) Brand.Blue700 else Brand.Blue100.copy(alpha = 0.8f))
}

@Composable
private fun Quick(label: String, icon: ImageVector, color: Color, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Color.White).pressCard(RoundedCornerShape(18.dp), onClick)
        .padding(vertical = 10.dp, horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(bg), Alignment.Center) { Icon(icon, null, tint = color, modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontSize = cappedSp(12f, 1.05f)), color = Brand.Slate800, maxLines = 1, softWrap = false)
    }
}

/** White card with an icon, title, small subtitle and a "link ›" on the right. */
@Composable
private fun SectionCard(title: String, subtitle: String, icon: ImageVector, color: Color, link: String, onLink: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).border(1.dp, Brand.Line, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(color), Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(17.dp)) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Brand.Slate500, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        content()
    }
}

/** A big number with its label and a small coloured chip under it. */
@Composable
private fun Column3(value: String, label: String, chip: String, color: Color, chipBg: Color, chipFg: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = (if (value.length > 7) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge).copy(fontWeight = FontWeight.ExtraBold),
            color = color, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Brand.Slate600, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(chip, Modifier.clip(RoundedCornerShape(6.dp)).background(chipBg).padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
            color = chipFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Mini(value: String, label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = color, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Brand.Slate500, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Long press anywhere on the cards → [onLong]. Listens before the cards do, and swallows the rest of that touch,
 * so the card under the finger is not opened as well. A scroll (finger moves) is not a long press.
 */
private fun Modifier.longPress(onLong: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
            true
        }
        if (ended == null) {
            onLong()
            do {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                ev.changes.forEach { it.consume() }
            } while (ev.changes.any { it.pressed })
        }
    }
}

/** A dashboard card; in arrange mode it gets a bar with ↑ ↓ and hide, and its own buttons are switched off. */
@Composable
private fun Arrangeable(arranging: Boolean, title: String, onMove: (Int) -> Unit, onHide: () -> Unit, content: @Composable () -> Unit) {
    if (!arranging) { content(); return }
    Column(Modifier.fillMaxWidth().border(2.dp, Brand.Blue500, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))) {
        Row(Modifier.fillMaxWidth().background(Brand.Blue700).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.DragIndicator, null, tint = Brand.Blue200, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Color.White)
            IconButton({ onMove(-1) }) { Icon(Icons.Rounded.ArrowUpward, "Move $title up", tint = Color.White) }
            IconButton({ onMove(1) }) { Icon(Icons.Rounded.ArrowDownward, "Move $title down", tint = Color.White) }
            IconButton(onHide) { Icon(Icons.Rounded.VisibilityOff, "Hide $title", tint = Color.White) }
        }
        Box(Modifier.padding(6.dp)) {
            content()
            Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.25f)).clickable(remember { MutableInteractionSource() }, null) {})
        }
    }
}

/** One small box in the top card: "Spent today ₹0", "Profit in November ₹1,750". */
@Composable
private fun HeroBox(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.08f)).border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
        .padding(horizontal = 10.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Brand.Blue100.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = color, maxLines = 1)
    }
}

/** Sends a reminder through the Telegram bot to a connected person (the bot delivers it; nothing opens). */
private fun tgSend(scope: kotlinx.coroutines.CoroutineScope, ctx: Context, key: String, text: String) {
    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val ok = app.adhyayandesk.telegram.TelegramBot.sendLogged(key, app.adhyayandesk.telegram.TelegramBot.esc(text))
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            android.widget.Toast.makeText(ctx, if (ok) "Sent on Telegram ✓" else "Could not send on Telegram", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
