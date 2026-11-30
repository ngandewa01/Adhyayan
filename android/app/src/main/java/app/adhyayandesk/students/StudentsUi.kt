package app.adhyayandesk.students

import app.adhyayandesk.telegram.SentLog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import app.adhyayandesk.library.ENDING_DAYS
import app.adhyayandesk.library.pendingOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.adhyayandesk.AppSettings
import kotlinx.coroutines.launch
import app.adhyayandesk.data.*
import app.adhyayandesk.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

object Handoff {
    /** A filter to open the Students list with (from the dashboard). */
    var studentFilter by mutableStateOf<String?>(null)
}

private sealed interface Screen {
    data object List : Screen
    data class Form(val id: Long) : Screen
    data class Detail(val id: Long) : Screen
}

@Composable
fun StudentsTab(openNew: Boolean = false, openId: Long = 0, onOpened: () -> Unit = {}, onAdmit: (() -> Unit)? = null, onOpenMember: (Long) -> Unit = {},
                vm: StudentsViewModel = viewModel()) {
    var screen by remember { mutableStateOf<Screen>(Screen.List) }
    LaunchedEffect(openNew, openId) {
        if (openNew) { screen = Screen.Form(0); onOpened() }
        else if (openId > 0) { screen = Screen.Detail(openId); onOpened() }
    }
    BackHandler(enabled = screen != Screen.List) { screen = (screen as? Screen.Form)?.takeIf { it.id != 0L }?.let { Screen.Detail(it.id) } ?: Screen.List }
    AnimatedContent(screen, transitionSpec = {
        if (targetState == Screen.List) (slideInHorizontally { -it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { it / 5 } + fadeOut())
        else (slideInHorizontally { it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 5 } + fadeOut())
    }, label = "students") { s ->
        when (s) {
            is Screen.Form -> StudentForm(vm, s.id, onCancel = { screen = if (s.id == 0L) Screen.List else Screen.Detail(s.id) }, onSaved = { screen = Screen.Detail(it) })
            is Screen.Detail -> StudentDetail(vm, s.id, onBack = { screen = Screen.List }, onEdit = { screen = Screen.Form(s.id) })
            else -> StudentList(vm, onAdd = { onAdmit?.invoke() ?: run { screen = Screen.Form(0) } }, onOpen = { screen = Screen.Detail(it) })
        }
    }
}

// ───────────────────────── list ─────────────────────────

private val StudentSorts = listOf("new" to "Newest admitted", "name" to "Name A to Z", "due" to "Most due first", "next" to "Next due date", "balance" to "Highest balance", "paid" to "Recently paid")

@Composable
private fun StudentList(vm: StudentsViewModel, onAdd: () -> Unit, onOpen: (Long) -> Unit) {
    val all by vm.list.collectAsStateWithLifecycle()
    val members by vm.members.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("All") }
    LaunchedEffect(Handoff.studentFilter) { Handoff.studentFilter?.let { filter = it; Handoff.studentFilter = null } }
    val t = today()
    val current = all.filter { it.current }
    val former = all.filter { !it.current }
    val seatOf = members.filter { it.active && it.studentId != null }.associateBy { it.studentId!! }
    val courses = (AppSettings.courseList + current.map { it.course }).filter { it.isNotBlank() }.distinct()
    val chips = listOf("All") + courses + listOf("Fees due", "Paid", "Former")
    var q by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("new") }
    var sortOpen by remember { mutableStateOf(false) }
    val shown = (if (filter == "Former") former else current)
        .filter { q.isBlank() || it.name.contains(q, true) || it.mobile.contains(q) }
        .filter {
            when (filter) {
                "Fees due" -> it.dueNow > 0
                "Paid" -> it.totalFee > 0 && it.paid >= it.totalFee
                "All", "Former" -> true
                else -> it.course == filter
            }
        }
    val sorted = when (sort) {
        "name" -> shown.sortedBy { it.name.lowercase() }
        "due" -> shown.sortedByDescending { it.dueNow }
        "next" -> shown.sortedBy { it.nextDue ?: Long.MAX_VALUE }
        "balance" -> shown.sortedByDescending { (it.totalFee - it.paid).coerceAtLeast(0) }
        "paid" -> shown.sortedByDescending { it.lastPaidOn ?: Long.MIN_VALUE } // latest payment first; nobody-paid-yet last
        else -> shown.sortedByDescending { it.joinedOn }
    }
    HeroPage("Students", null,
        actions = { PillButton("Admit", onAdd, Brand.Saffron500, Icons.Rounded.Add) },
        header = {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.forEach { c ->
                    val sel = c == filter
                    Text(chipLabel(c, current, former.size),
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) Color.White else Color.White.copy(alpha = 0.12f)).clickable { filter = c }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelMedium, color = if (sel) Brand.Blue700 else Brand.Blue50, maxLines = 1)
                }
            }
        }) {
        Column {
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchBox(q, { q = it }, "Search name or mobile", Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Box {
                    IconButton({ sortOpen = true }) { Icon(Icons.Rounded.Sort, "Sort", tint = Brand.Blue700) }
                    DropdownMenu(sortOpen, { sortOpen = false }, containerColor = Color.White) {
                        StudentSorts.forEach { (k, l) ->
                            DropdownMenuItem({ Text(l, color = if (sort == k) Brand.Blue700 else Brand.Ink) }, { sort = k; sortOpen = false })
                        }
                    }
                }
            }
            if (shown.isEmpty()) EmptyState(Icons.Rounded.School,
                if (all.isEmpty()) "No students yet" else if (filter == "Former") "No former students" else "No matches",
                if (all.isEmpty()) "Tap “Admit” to add your first student." else if (filter == "Former") "Students who finish or leave are kept here with their records." else "Try a different name or filter.")
            else LazyColumn(contentPadding = PaddingValues(14.dp, 16.dp, 14.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(sorted, key = { it.id }) { s -> StudentCard(s, seatOf[s.id], t) { onOpen(s.id) } }
            }
        }
    }
}

/** "VA-2026-07": receipt prefix, joining year, student number. */
fun rollNo(id: Long, joinedOn: Long) = "${AppSettings.receiptPrefix}-${if (joinedOn > 0) LocalDate.ofEpochDay(joinedOn).year else LocalDate.now().year}-${id.toString().padStart(2, '0')}"

@Composable
private fun Pill(text: String, fg: Color, bg: Color) {
    Text(text, Modifier.clip(RoundedCornerShape(6.dp)).background(bg).border(1.dp, fg.copy(alpha = 0.2f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1)
}

@Composable
private fun StudentCard(s: StudentWithFees, seat: LibraryMember?, t: Long, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var sendFor by remember { mutableStateOf<String?>(null) } // "wa" or "tg": the message preview opened from the card buttons
    val sentLog by SentLog.items.collectAsStateWithLifecycle()
    val sentToday = sentLog.firstOrNull { it.ok && it.key == "s${s.id}" && SentLog.isToday(it.at) && it.kind != "Birthday" && it.kind != "Receipt" } // a reminder that already went today
    val left = (s.totalFee - s.paid).coerceAtLeast(0)
    // status colour down the left edge: red overdue, amber due within a week, green cleared
    val edgeColor = when {
        !s.current -> Color.Transparent
        s.nextDue != null && s.nextDue < t && s.dueNow > 0 -> Brand.Red600
        left == 0L -> Brand.Green600
        s.nextDue != null && s.nextDue <= t + 7 -> Brand.Saffron500
        else -> Color.Transparent
    }
    val status = when {
        !s.current -> "Left ${s.leftOn?.let { shortDate(it) } ?: ""}" + if (left > 0) " · ${rupees(left)} unpaid" else ""
        left == 0L -> "All instalments cleared ✓"
        s.nextDue != null && s.nextDue < t -> "Overdue ${rupees(s.dueNow)} since ${shortDate(s.nextDue)}"
        s.nextDue != null -> "Next due ${rupees(s.nextDueAmount)} · ${shortDate(s.nextDue)}"
        else -> "${rupees(left)} to pay"
    }
    val statusColor = when {
        left == 0L && s.current -> Brand.Green700
        s.nextDue != null && s.nextDue < t && s.current -> Brand.Red600
        else -> Brand.Slate600
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).pressCard(RoundedCornerShape(18.dp), onClick)
        .statusEdge(edgeColor, 18.dp)
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            if (s.photo.isNotBlank()) Avatar(s.name, 42.dp, photo = s.photo)
            else Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Brand.Blue100), Alignment.Center) {
                Text(initials(s.name), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Blue700)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(s.course, s.batch.ifBlank { null }).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Brand.Blue700, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(rollNo(s.id, s.joinedOn) + if (s.mobile.isNotBlank()) "  ·  +91 ${s.mobile}" else "", style = MaterialTheme.typography.labelSmall, color = Brand.Slate500, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (seat != null || s.advance > 0 || s.khataKey.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (seat != null) {
                val xl = seat.seatType.contains("leg", true) || seat.seatType.contains("xl", true)
                Pill("Seat ${seat.seatNo}" + if (seat.seatType.isNotBlank()) " (${seat.seatType})" else "", if (xl) Brand.Violet700 else Brand.Slate600, if (xl) Color(0xFFF5F3FF) else Brand.Slate50)
                if (seat.hasLocker) Pill(if (seat.lockerNo == "-") "Locker" else "Locker ${seat.lockerNo}", Color(0xFF4338CA), Color(0xFFEEF2FF))
            }
            if (s.advance > 0) Pill("Advance ${rupees(s.advance)}", Brand.Amber700, Brand.Amber50)
            if (s.khataKey.isNotBlank()) Pill("Old book", Brand.Slate600, Brand.Slate50)
        }
        // one money display for everyone
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.Slate50).border(1.dp, Brand.Line, RoundedCornerShape(12.dp)).padding(vertical = 7.dp)) {
            listOf(Triple("Total", rupees(s.totalFee), Brand.Ink), Triple("Paid", rupees(minOf(s.paid, s.totalFee)), Brand.Green600),
                Triple("Balance", rupees(left), if (left > 0) Brand.Saffron500 else Brand.Green600)).forEach { (l, v, c) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(l, style = MaterialTheme.typography.labelSmall, color = Brand.Slate500)
                    Text(v, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c, maxLines = 1)
                }
            }
        }
        HorizontalDivider(color = Brand.Line)
        Text(status, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = statusColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (sentToday != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Brand.Green600))
            Text("Reminder sent today · Telegram · ${SentLog.timeOf(sentToday.at)}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Brand.Green700)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.mobile.isNotBlank()) CallCircle({ Contact.call(ctx, s.mobile) })
            if (s.mobile.isNotBlank()) WhatsAppCircle({ sendFor = "wa" })
            // Telegram only for students connected to the bot; a tick when a reminder already went today
            if (app.adhyayandesk.telegram.TelegramBot.isLinked("s${s.id}")) TelegramCircle({ sendFor = "tg" }, sentToday = sentToday != null)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(50)).background(Brand.Blue50).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Manage plan", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Brand.Blue700, maxLines = 1, softWrap = false)
                Icon(Icons.Rounded.ChevronRight, null, tint = Brand.Blue700, modifier = Modifier.size(16.dp))
            }
        }
        sendFor?.let { ch -> CardMessageSheet(s, ch, t, sentToday?.let { "Already sent today at ${SentLog.timeOf(it.at)}. Send again only if needed." }) { sendFor = null } }
    }
}

// ───────────────────────── form ─────────────────────────

private data class PlanRow(val amount: String, val due: Long, val label: String = "")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePill(epochDay: Long, onChange: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.height(56.dp).clip(RoundedCornerShape(16.dp)).background(Brand.Slate50).border(1.dp, Brand.Line, RoundedCornerShape(16.dp))
            .clickable { open = true }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CalendarMonth, null, tint = Brand.Blue600, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(shortDate(epochDay) + " ’" + LocalDate.ofEpochDay(epochDay).year % 100, style = MaterialTheme.typography.labelLarge, color = Brand.Slate800)
    }
    if (open) {
        val st = rememberDatePickerState(initialSelectedDateMillis = epochDay * 86_400_000L)
        DatePickerDialog(onDismissRequest = { open = false },
            confirmButton = { TextButton({ st.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()) }; open = false }) { Text("Done") } },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } }) { DatePicker(st) }
    }
}

private val FormSteps = listOf("Student", "Family & ID", "Course & fees", "Installments")

@Composable
private fun StudentSteps(step: Int, titles: List<String>) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(titles.size) { i -> Box(Modifier.size(if (i == step) 22.dp else 8.dp, 8.dp).clip(RoundedCornerShape(4.dp)).background(if (i <= step) Brand.Blue700 else Brand.Line)) }
        Spacer(Modifier.width(6.dp))
        Text("Step ${step + 1} of ${titles.size} · ${titles[step]}", style = MaterialTheme.typography.labelMedium, color = Brand.Slate600)
    }
}

@Composable
private fun StudentForm(vm: StudentsViewModel, id: Long, onCancel: () -> Unit, onSaved: (Long) -> Unit) {
    val existing by remember(id) { vm.student(id) }.collectAsStateWithLifecycle(null)
    val existingPlan by remember(id) { vm.installments(id) }.collectAsStateWithLifecycle(emptyList())
    val others by vm.list.collectAsStateWithLifecycle()
    val members by vm.members.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf(id == 0L) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step = step - 1 }
    var tried by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val formCtx = LocalContext.current
    var pendingSync by remember { mutableStateOf<PendingSync?>(null) } // "update the linked Abhyasika member too?"
    var name by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var telegram by remember { mutableStateOf("") } // kept as it is; the app links Telegram through the bot
    var aadhaar by remember { mutableStateOf("") }
    var course by remember { mutableStateOf(AppSettings.courseList.first()) }
    var batch by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf<Long?>(null) }
    var photo by remember { mutableStateOf("") }
    var aadhaarPhoto by remember { mutableStateOf("") }
    var guardian by remember { mutableStateOf("") }
    var guardianMobile by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var viewPhoto by remember { mutableStateOf<String?>(null) }
    var fee by remember { mutableStateOf("") }
    var count by remember { mutableIntStateOf(AppSettings.defaultInstallments) }
    var first by remember { mutableLongStateOf(today()) }
    var joined by remember { mutableLongStateOf(today()) }
    val rows = remember { mutableStateListOf<PlanRow>() }
    var customised by remember { mutableStateOf(false) }
    // a change that would replace a hand-made plan waits for a yes
    var pendingSplit by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(existing, existingPlan) {
        val s = existing
        // wait for the plan too, except for students with no fee (imported from the old khata: they have no plan)
        if (!loaded && s != null && (existingPlan.isNotEmpty() || s.totalFee == 0L)) {
            name = s.name; mobile = s.mobile; aadhaar = s.aadhaar; course = s.course; fee = s.totalFee.toString(); joined = s.joinedOn
            batch = s.batch; dob = s.dob; photo = s.photo; aadhaarPhoto = s.aadhaarPhoto; telegram = s.telegram
            guardian = s.guardianName; guardianMobile = s.guardianMobile; address = s.address
            if (existingPlan.isNotEmpty()) {
                count = existingPlan.size; first = existingPlan.first().dueOn
                rows.clear(); rows.addAll(existingPlan.map { PlanRow(it.amount.toString(), it.dueOn, it.label) })
                customised = true
            }
            loaded = true
        }
    }
    val feeN = fee.toLongOrNull() ?: 0L
    LaunchedEffect(feeN, count, first, customised, loaded) {
        if (loaded && !customised) { rows.clear(); if (feeN > 0) rows.addAll(buildPlan(feeN, count, LocalDate.ofEpochDay(first)).map { PlanRow(it.amount.toString(), it.dueOn) }) }
    }
    val planTotal = rows.sumOf { it.amount.toLongOrNull() ?: 0L }
    val planOk = rows.isNotEmpty() && rows.all { (it.amount.toLongOrNull() ?: 0) > 0 } && planTotal == feeN
    // students imported from the old khata may have no number and no fee yet: their money is on the khata
    val khataLinked = existing?.khataKey?.isNotBlank() == true
    // the number is only checked when it is new or changed; a student's own number, and their own linked seat, are never a duplicate
    val mobileUnchanged = existing?.mobile?.takeLast(10) == mobile
    val dupMsg = if (mobile.length != 10 || mobileUnchanged) null else when {
        others.any { it.id != id && it.mobile.takeLast(10) == mobile } -> "Already a student"
        members.any { it.active && it.studentId != id && it.mobile.takeLast(10) == mobile } -> "Already an Abhyasika member"
        else -> null
    }
    // one plain reason per step, so the disabled button always says what is missing
    val detailsReason = when {
        name.isBlank() -> "Enter the student's name"
        mobile.isEmpty() && khataLinked -> null
        mobile.length < 10 -> "Enter the 10-digit mobile number"
        dupMsg != null -> dupMsg
        else -> null
    }
    val familyReason = if (aadhaar.isNotEmpty() && aadhaar.length != 12) "Aadhaar needs 12 digits, or clear it" else null
    val feeReason = when {
        khataLinked && feeN == 0L -> null
        feeN <= 0 -> "Enter the total course fee"
        else -> null
    }
    val planReason = when {
        feeN <= 0 -> null
        rows.isEmpty() -> "Add at least one installment"
        rows.any { (it.amount.toLongOrNull() ?: 0L) <= 0 } -> "Every installment needs an amount"
        planTotal < feeN -> "${rupees(feeN - planTotal)} is not in any installment"
        planTotal > feeN -> "Installments add up to ${rupees(planTotal - feeN)} too much"
        else -> null
    }
    val stepProblem = when (step) { 0 -> detailsReason; 1 -> familyReason; 2 -> feeReason; else -> planReason }
    val firstProblem = detailsReason ?: familyReason ?: feeReason ?: planReason
    val photoPicker = rememberPhotoPicker("Student photo", photo.isNotBlank(), { photo = it }, { photo = "" })
    val aadhaarPicker = rememberPhotoPicker("Aadhaar card photo", aadhaarPhoto.isNotBlank(), { aadhaarPhoto = it }, { aadhaarPhoto = "" })
    HideBottomNav()
    HeroPage(if (id == 0L) "New student" else "Edit student", null, onBack = if (step > 0) ({ step = step - 1 }) else onCancel) {
        Column(Modifier.weight(1f).verticalScroll(scroll).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.height(4.dp))
            StudentSteps(step, FormSteps)
            when (step) {
                0 -> {
                    PhotoAvatarEdit(name, photo, photoPicker.open)
                    FormCard("Student", Icons.Rounded.Person) {
                        Field(name, { name = it }, "Full name", Icons.Rounded.Person, isError = tried && name.isBlank())
                        PhoneField(mobile, { mobile = it }, onName = { if (name.isBlank()) name = it },
                            supporting = when {
                                dupMsg != null -> dupMsg
                                mobile.isNotEmpty() && mobile.length < 10 -> "Enter all 10 digits"
                                else -> null
                            }, isError = dupMsg != null || (mobile.isNotEmpty() && mobile.length < 10) || (tried && mobile.length < 10 && !khataLinked))
                        OptionalDateField("Date of birth (optional)", dob, { dob = it })
                        DateField("Joining date", joined, { joined = it })
                    }
                }
                1 -> FormCard("Family & ID", Icons.Rounded.Home) {
                    DigitsField("Aadhaar number", aadhaar, 12, { aadhaar = it }, Icons.Rounded.CreditCard,
                        supporting = if (aadhaar.isNotEmpty() && aadhaar.length < 12) "Enter all 12 digits" else "Optional · kept only on this phone", isError = aadhaar.isNotEmpty() && aadhaar.length < 12)
                    DocPhoto("Aadhaar card photo", aadhaarPhoto, aadhaarPicker.open) { viewPhoto = aadhaarPhoto }
                    Field(guardian, { guardian = it }, "Parent / guardian name (optional)", Icons.Rounded.Person)
                    DigitsField("Guardian mobile (optional)", guardianMobile, 10, { guardianMobile = it }, Icons.Rounded.Phone, phone = true)
                    Field(address, { address = it }, "Address (optional)", Icons.Rounded.Home, singleLine = false, minLines = 2)
                }
                2 -> FormCard("Course & fees", Icons.Rounded.School, Brand.Saffron600) {
                    ChoicePills(AppSettings.courseList, course, { course = it })
                    if (AppSettings.batchList.isNotEmpty()) {
                        Text("Batch", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                        ChoicePills(AppSettings.batchList, batch, { batch = if (batch == it) "" else it })
                    }
                    DigitsField("Total course fee", fee, 7, { fee = it }, prefix = "₹ ")
                    Stepper("Installments", count, 1..24) { n -> if (customised) pendingSplit = { count = n; customised = false } else count = n }
                    DateField("First installment due", first, { d -> if (customised) pendingSplit = { first = d; customised = false } else first = d })
                }
                else -> {
                    if (rows.isEmpty()) Text("Enter the total fee on the previous step to build the plan.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    else FormCard("Installment plan", Icons.Rounded.Timeline, Brand.Violet700) {
                        Text("Equal split, or change any amount, date or name. Amounts must add up to the fee.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                        rows.forEachIndexed { i, r ->
                            Field(r.label, { v -> rows[i] = r.copy(label = v.take(30)); customised = true }, "Name of installment ${i + 1} (optional)",
                                supporting = "e.g. Admission, Prelims, Mains")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DigitsField("Amount ${i + 1}", r.amount, 7, { v -> rows[i] = r.copy(amount = v); customised = true }, prefix = "₹ ", modifier = Modifier.weight(1f))
                                if (rows.size > 1) IconButton({ rows.removeAt(i); customised = true }, Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, "Remove", tint = Brand.Slate400) }
                            }
                            DatePill(r.due) { d -> rows[i] = r.copy(due = d); customised = true }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SoftButton("Add installment", {
                                val last = rows.lastOrNull()?.due ?: first
                                rows.add(PlanRow((feeN - planTotal).coerceAtLeast(0).toString(), LocalDate.ofEpochDay(last).plusMonths(1).toEpochDay())); customised = true
                            }, Modifier.weight(1f), icon = Icons.Rounded.Add)
                            if (customised) { Spacer(Modifier.width(10.dp)); SoftButton("Split equally", { customised = false }, color = Brand.Slate600, icon = Icons.Rounded.Refresh) }
                        }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (planOk) Brand.Green50 else Brand.Red50).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (planOk) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, tint = if (planOk) Brand.Green600 else Brand.Red600)
                            Spacer(Modifier.width(8.dp))
                            Text(if (planOk) "Plan adds up to ${rupees(feeN)}" else if (planTotal < feeN) "${rupees(feeN - planTotal)} still to place in the plan" else "Plan is ${rupees(planTotal - feeN)} more than the fee",
                                style = MaterialTheme.typography.labelLarge, color = if (planOk) Brand.Green700 else Brand.Red700)
                        }
                    }
                }
            }
            pendingSplit?.let { apply ->
                ConfirmDialog("Replace your custom plan?", "Your edited amounts and dates are replaced with an equal split.", "Replace",
                    onConfirm = { apply(); pendingSplit = null }, onDismiss = { pendingSplit = null })
            }
            Spacer(Modifier.height(8.dp))
        }
        BottomBar {
            SoftButton(if (step == 0) "Cancel" else "Back", { if (step == 0) onCancel() else step = step - 1 }, Modifier.weight(1f), color = Brand.Slate600)
            if (step < FormSteps.size - 1) PrimaryButton("Next", {
                if (stepProblem == null) { step = step + 1; tried = false } else { tried = true; scope.launch { scroll.animateScrollTo(0) } }
            }, Modifier.weight(1.6f), icon = Icons.AutoMirrored.Rounded.ArrowForward)
            else PrimaryButton(if (id == 0L) "Add student" else "Save changes", {
                if (firstProblem != null) { tried = true; scope.launch { scroll.animateScrollTo(0) }; return@PrimaryButton }
                val s = (existing ?: Student(name = "", mobile = "", totalFee = 0, joinedOn = joined)).copy(
                    id = if (id == 0L) 0 else id, name = name.trim(), mobile = mobile, aadhaar = aadhaar, course = course, totalFee = feeN, joinedOn = joined,
                    batch = batch, dob = dob, photo = photo, aadhaarPhoto = aadhaarPhoto, telegram = telegram,
                    guardianName = guardian.trim(), guardianMobile = guardianMobile, address = address.trim())
                val plan = rows.sortedBy { it.due }.mapIndexed { i, r -> Installment(studentId = s.id, number = i + 1, amount = r.amount.toLong(), dueOn = r.due, label = r.label.trim()) }
                // a student linked to an Abhyasika member: shared details changed here are offered to the member too
                val old = existing
                val seatMember = if (id != 0L && old != null) members.firstOrNull { it.studentId == id } else null
                val lines = if (old != null && seatMember != null) sharedChangeLines(old.shared(), s.shared(), seatMember.shared()) else emptyList()
                if (old != null && seatMember != null && lines.isNotEmpty()) pendingSync = PendingSync("Abhyasika member", lines,
                    both = {
                        vm.save(s, plan, onSaved)
                        scope.launch { AppDb.get(formCtx).library().updateMember(seatMember.takeShared(old.shared(), s.shared())) }
                    },
                    onlyHere = { vm.save(s, plan, onSaved) })
                else vm.save(s, plan, onSaved)
            }, Modifier.weight(1.6f), icon = Icons.Rounded.Check)
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
    pendingSync?.let { p -> SyncPrompt(p) { pendingSync = null } }
}

// ───────────────────────── detail ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudentDetail(vm: StudentsViewModel, id: Long, onBack: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    val s by remember(id) { vm.student(id) }.collectAsStateWithLifecycle(null)
    val plan by remember(id) { vm.installments(id) }.collectAsStateWithLifecycle(emptyList())
    val payments by remember(id) { vm.payments(id) }.collectAsStateWithLifecycle(emptyList())
    val seat by remember(id) { vm.memberFor(id) }.collectAsStateWithLifecycle(null)
    val members by vm.members.collectAsStateWithLifecycle()
    var payFor by remember { mutableStateOf<Long?>(null) } // suggested amount
    var linking by remember { mutableStateOf(false) }
    var refund by remember { mutableStateOf(false) }
    var resplit by remember { mutableStateOf(false) }
    var split by remember { mutableStateOf(false) }
    var remind by remember { mutableStateOf(false) }
    var tgMessage by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletePay by remember { mutableStateOf<StudentPayment?>(null) }
    var editPay by remember { mutableStateOf<StudentPayment?>(null) }
    var saved by remember { mutableStateOf<StudentPayment?>(null) }
    var showAadhaar by remember { mutableStateOf(false) }
    var viewPhoto by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    HideBottomNav()
    val st = s ?: return
    val t = today()
    val paid = payments.sumOf { it.amount }
    val balance = (st.totalFee - paid).coerceAtLeast(0)
    val statuses = allocate(plan, paid)
    val next = statuses.firstOrNull { !it.fullyPaid }
    val latestPay = payments.maxWithOrNull(compareBy({ it.paidOn }, { it.id }))
    val frac = if (st.totalFee == 0L) 0f else paid.toFloat() / st.totalFee

    var receiptFor by remember { mutableStateOf<StudentPayment?>(null) }
    fun receipt(p: StudentPayment) { receiptFor = p }
    fun receiptOf(p: StudentPayment): ReceiptData {
        val before = payments.filter { it.paidOn < p.paidOn || (it.paidOn == p.paidOn && it.id < p.id) }.sumOf { it.amount }
        val upTo = before + p.amount
        val k = allocate(plan, before).indexOfFirst { !it.fullyPaid } + 1
        val nextAfter = allocate(plan, upTo).firstOrNull { !it.fullyPaid }
        val note = p.note.replace("From old book", "Old book")
        return ReceiptData("${AppSettings.receiptPrefix}-S${p.id.toString().padStart(5, '0')}", p.paidOn, "FEE RECEIPT", st.name,
            listOf("Mobile" to "+91 ${st.mobile}"), p.amount,
            listOf("Total fee" to rupees(st.totalFee), "Paid so far" to rupees(upTo), "Balance" to rupees((st.totalFee - upTo).coerceAtLeast(0))),
            forText = "${st.course} course fee" + if (st.batch.isNotBlank()) " · ${st.batch} batch" else "",
            forSub = listOfNotNull(if (k > 0 && plan.size > 1) "Installment $k of ${plan.size}" else null, p.mode.ifBlank { null }, note.ifBlank { null }).joinToString(" · "),
            nextAmount = nextAfter?.remaining ?: 0L, nextDue = nextAfter?.inst?.dueOn)
    }

    val m = seat
    val planType = when {
        plan.size <= 1 -> "Full"
        plan.maxOf { it.amount } - plan.minOf { it.amount } <= plan.size -> "Equal"
        else -> "Unequal"
    }
    val seatDue = m?.let { pendingOf(it, t) } ?: 0L // same pending figure as the member page
    Column(Modifier.fillMaxSize().background(Color.White)) {
        // header like the prototype's student sheet
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${rollNo(st.id, st.joinedOn)} · $planType plan".uppercase(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Blue700, maxLines = 1)
                Text(st.name, style = MaterialTheme.typography.titleLarge, color = Brand.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            HeaderButton(Icons.Rounded.Call, "Call", Brand.Blue700) { Contact.call(ctx, st.mobile) }
            HeaderButton(Icons.Rounded.Edit, "Edit", Brand.Slate600, onEdit)
            HeaderButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", Brand.Slate600, onBack)
        }
        HorizontalDivider(color = Brand.Line)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (st.leftOn != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.Slate50).border(1.dp, Brand.Slate200, RoundedCornerShape(16.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, null, tint = Brand.Slate600); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Former student", style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                    Text("${st.leftReason.ifBlank { "Left" }} · ${st.leftOn.asDate()}", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                }
                PillButton("Make current", { vm.update(st.copy(leftOn = null, leftReason = "")) }, Brand.Blue700)
            }

            // fee components (course + Abhyasika seat + locker)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.Slate50).border(1.dp, Brand.Slate200.copy(alpha = 0.7f), RoundedCornerShape(16.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FeeLine("Course fee", rupees(st.totalFee))
                if (m != null) {
                    FeeLine("Seat ${m.seatNo} · monthly", rupees(m.monthlyFee - m.lockerFee))
                    if (m.hasLocker) FeeLine("Locker · monthly", rupees(m.lockerFee))
                }
                HorizontalDivider(Modifier.padding(top = 2.dp), color = Brand.Slate200)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Course balance", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Slate800)
                    Text(rupees(balance), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = if (balance > 0) Brand.Saffron500 else Brand.Green700)
                }
                if (m != null) {
                    // a quiet line: the paid-till date in grey, and one soft pill that carries the state (red due, amber soon, green paid)
                    val soon = m.validTill - t in 0..ENDING_DAYS
                    val (pillText, fg, bg) = when {
                        seatDue > 0 -> Triple("${rupees(seatDue)} due", Brand.Red600, Color(0xFFFDECEA))
                        soon -> Triple(if (m.validTill == t) "Due today" else "Due in ${m.validTill - t} days", Brand.Saffron700, Color(0xFFFFF6E5))
                        else -> Triple("Paid", Brand.Green700, Color(0xFFE8F6EE))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(fg))
                        Text("Seat paid till ${m.validTill.asDate()}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
                        Pill(pillText, fg, bg)
                    }
                }
                else if (st.leftOn == null) Text("+ Link an Abhyasika seat", Modifier.clip(RoundedCornerShape(8.dp)).clickable { linking = true }.padding(vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Brand.Blue700)
            }

            // refundable deposit and advance credit
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val held = m != null && m.depositPaid && m.depositReturnedOn == null && m.deposit > 0
                // the deposit is for an Abhyasika seat only: shown when the student has one (Combo)
                if (m != null && m.deposit > 0) MoneyBox("REFUNDABLE DEPOSIT", rupees(m?.deposit ?: 0) + " (" + when { m == null || m.deposit == 0L -> "None"; held -> "Held"; m.depositReturnedOn != null -> "Refunded"; else -> "Not paid" } + ")",
                    Brand.Green700, Brand.Green50, if (held) "Refund deposit" else null, Modifier.weight(1f).fillMaxHeight()) { refund = true }
                // the advance box only when there is an advance (no empty boxes)
                if (advanceOf(paid, plan, t) > 0) MoneyBox("ADVANCE CREDIT", rupees(advanceOf(paid, plan, t)), Brand.Amber700, Brand.Amber50, if (balance > 0) "+ Add ${rupees(minOf(balance, 1000L))} advance" else null,
                    Modifier.weight(1f).fillMaxHeight()) { payFor = minOf(balance, 1000L) }
            }

            // installment schedule
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("INSTALLMENT SCHEDULE", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Brand.Slate600)
                if (balance > 0 && statuses.count { !it.fullyPaid } > 1) Text("Split the rest equally", Modifier.clickable { resplit = true },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), color = Brand.Blue700)
            }
            val paidOn = paidDates(statuses, payments)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                statuses.forEach { s2 -> ScheduleRow(s2, paidOn[s2.inst.number], t, onCollect = { payFor = s2.remaining }) }
            }
            if (balance > 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton("Record payment", { payFor = next?.remaining ?: balance }, Modifier.weight(1f), icon = Icons.Rounded.Add)
                if (next != null) SoftButton("Send reminder", { remind = true }, Modifier.weight(1f), color = Brand.Saffron600, icon = Icons.Rounded.NotificationsActive)
            }
            val splitRest = leftToSplit(st.totalFee, plan, paid)
            if (balance > 0 && splitRest > 0) SoftButton("Custom split of ${rupees(splitRest)}", { split = true }, Modifier.fillMaxWidth(), icon = Icons.Rounded.DateRange)
            else Text("All installments cleared ✓", style = MaterialTheme.typography.labelLarge, color = Brand.Green700)

                SectionHeader("Payments received", action = if (payments.isNotEmpty()) rupees(paid) else null)
                if (payments.isEmpty()) Text("No payments yet. Tap “Record a payment” when the student pays.", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                else Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(vertical = 6.dp)) {
                    payments.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp, end = 16.dp), color = Brand.Line)
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconTile(when (p.mode) { "UPI" -> Icons.Rounded.QrCode2; "Bank" -> Icons.Rounded.AccountBalance; else -> Icons.Rounded.Payments },
                                when (p.mode) { "UPI" -> Brand.Violet700; "Bank" -> Brand.Blue600; else -> Brand.Green600 }, 40.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("+ " + rupees(p.amount), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Green700)
                                Text(p.paidOn.asDate() + (if (p.mode.isNotBlank()) " · ${p.mode}" else "") + (if (p.note.isNotBlank()) " · ${p.note.replace("From old book", "Old book")}" else ""),
                                    style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, maxLines = 1)
                            }
                            SmallIconButton(Icons.Rounded.ReceiptLong, "Receipt", Brand.Blue600) { receiptFor = p }
                            Spacer(Modifier.width(6.dp))
                            SmallIconButton(Icons.Rounded.Edit, "Edit payment", Brand.Slate600) { editPay = p }
                        }
                    }
                }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Brand.Line, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 4.dp)) {
                InfoRow(Icons.Rounded.Phone, "Mobile", "+91 ${st.mobile}", trailing = { CopyButton(st.mobile) })
                HorizontalDivider(color = Brand.Line)
                val linked = app.adhyayandesk.telegram.TelegramBot.isLinked("s${st.id}")
                InfoRow(TelegramPlane, "Telegram", if (linked) "Connected ✓" else "Not connected yet") {
                    if (!linked) PillButton("Send invite", {
                        if (app.adhyayandesk.telegram.TelegramBot.connected) Contact.whatsapp(ctx, st.mobile, app.adhyayandesk.telegram.TelegramBot.invite("s${st.id}"))
                        else android.widget.Toast.makeText(ctx, "Connect your Telegram bot first: Settings → Telegram bot", android.widget.Toast.LENGTH_LONG).show()
                    }, Color(0xFF0284C7))
                    else PillButton("Message", { tgMessage = true }, Color(0xFF0284C7), TelegramPlane)
                }
                HorizontalDivider(color = Brand.Line)
                InfoRow(Icons.Rounded.School, "Course", st.course + (if (st.batch.isNotBlank()) " · ${st.batch}" else "") + " · joined ${st.joinedOn.asDate()}")
                if (st.dob != null) { HorizontalDivider(color = Brand.Line); InfoRow(Icons.Rounded.Cake, "Birthday", LocalDate.ofEpochDay(st.dob).format(java.time.format.DateTimeFormatter.ofPattern("dd MMMM yyyy"))) }
                HorizontalDivider(color = Brand.Line)
                if (st.guardianName.isNotBlank() || st.guardianMobile.isNotBlank()) {
                    InfoRow(Icons.Rounded.Person, "Parent / guardian", listOf(st.guardianName, st.guardianMobile.takeIf { it.isNotBlank() }?.let { "+91 $it" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "))
                    HorizontalDivider(color = Brand.Line)
                }
                if (st.address.isNotBlank()) { InfoRow(Icons.Rounded.Home, "Address", st.address); HorizontalDivider(color = Brand.Line) }
                InfoRow(Icons.Rounded.CreditCard, "Aadhaar", if (st.aadhaar.isBlank()) "Not added" else if (showAadhaar) st.aadhaar.chunked(4).joinToString(" ") else maskAadhaar(st.aadhaar)) {
                    if (st.aadhaar.isNotBlank()) SmallIconButton(if (showAadhaar) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Show", Brand.Slate500) { showAadhaar = !showAadhaar }
                }
                if (st.aadhaarPhoto.isNotBlank()) { DocPhoto("Aadhaar card photo", st.aadhaarPhoto, onEdit) { viewPhoto = st.aadhaarPhoto }; Spacer(Modifier.height(8.dp)) }
            }
                NotesSection("STUDENT", st.id)
                // one button per line so the full names fit with large text
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SoftButton("Admission form", {
                        shareAdmissionForm(ctx, AdmissionDoc("ADMISSION FORM", "${AppSettings.receiptPrefix}-A${st.id.toString().padStart(4, '0')}", st.joinedOn,
                            st.name, st.mobile, st.photo, listOfNotNull(st.course, st.batch.ifBlank { null }, "Joined ${st.joinedOn.asDate()}"),
                            st.dob, st.aadhaar, st.guardianName, st.guardianMobile, st.address, "FEES · TOTAL ${rupees(st.totalFee)}",
                            statuses.map { s2 -> Triple("Installment ${s2.inst.number} · ${s2.inst.dueOn.asDate()}", rupees(s2.inst.amount),
                                if (s2.fullyPaid) "PAID" else "${rupees(s2.remaining)} DUE") }))
                    }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Description)
                    if (st.leftOn == null) SoftButton("Mark as former student", { leaving = true }, Modifier.fillMaxWidth(), color = Brand.Slate600, icon = Icons.Rounded.History)
                    SoftButton("Delete student", { confirmDelete = true }, Modifier.fillMaxWidth(), color = Brand.Red600, icon = Icons.Rounded.DeleteOutline)
                }
                Spacer(Modifier.height(20.dp))
        }
    }

    payFor?.let { suggested ->
        var amount by remember { mutableStateOf(suggested.toString()) }
        var mode by remember { mutableStateOf("Cash") }
        var date by remember { mutableLongStateOf(t) }
        var note by remember { mutableStateOf("") }
        val a = amount.toLongOrNull() ?: 0
        ModalBottomSheet({ payFor = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetTitle("Record a payment", "Balance ${rupees(balance)} · any amount is fine")
                DigitsField("Amount received", amount, 7, { amount = it }, prefix = "₹ ",
                    supporting = when {
                        a <= 0L -> "Enter the amount"
                        a > balance -> "More than the balance of ${rupees(balance)}"
                        next != null && a > next.remaining -> "${rupees(a - next.remaining)} extra is kept as advance"
                        else -> null
                    }, isError = a > balance)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (next != null && next.remaining != balance) SoftButton("This installment ${rupees(next.remaining)}", { amount = next.remaining.toString() }, color = Brand.Blue700)
                    SoftButton("Full balance ${rupees(balance)}", { amount = balance.toString() }, color = Brand.Green700)
                }
                Text("Paid by", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                ModeChoice(mode) { mode = it }
                DateField("Date received", date, { date = it })
                Field(note, { note = it }, "Note (optional), e.g. cheque no.", Icons.Rounded.EditNote)
                PrimaryButton("Save payment", {
                    vm.pay(StudentPayment(studentId = st.id, amount = a, paidOn = date, mode = mode, note = note.trim())) { saved = it }
                    payFor = null
                }, Modifier.fillMaxWidth(), enabled = a in 1..balance, icon = Icons.Rounded.Check)
            }
        }
    }
    saved?.let { p ->
        AlertDialog({ saved = null }, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
            icon = { IconTile(Icons.Rounded.CheckCircle, Brand.Green600, 52.dp, filled = true) },
            title = { Text("${rupees(p.amount)} received") },
            text = { Text("Share a receipt with ${st.name}?", color = Brand.Slate500) },
            confirmButton = { TextButton({ receipt(p); saved = null }) { Text("Share receipt", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ saved = null }) { Text("Done") } })
    }
    if (tgMessage) {
        var msg by remember { mutableStateOf("") }
        var sending by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        ModalBottomSheet({ tgMessage = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetTitle("Message on Telegram", "To ${st.name} · sent by your bot")
                Field(msg, { msg = it }, "Type your message", singleLine = false, minLines = 4)
                PrimaryButton(if (sending) "Sending…" else "Send", {
                    sending = true
                    scope.launch {
                        val ok = app.adhyayandesk.telegram.TelegramBot.sendLogged("s${st.id}",
                            app.adhyayandesk.telegram.TelegramBot.esc(msg.trim()) + "\n\n— " + app.adhyayandesk.telegram.TelegramBot.esc(AppSettings.academyName))
                        sending = false
                        android.widget.Toast.makeText(ctx, if (ok) "Sent on Telegram ✓" else "Could not send. Check the bot in Settings → Telegram bot.", android.widget.Toast.LENGTH_LONG).show()
                        if (ok) tgMessage = false
                    }
                }, Modifier.fillMaxWidth(), enabled = msg.isNotBlank() && !sending, icon = TelegramPlane,
                    custom = Brush.linearGradient(listOf(Color(0xFF229ED9), Color(0xFF1C86BB))))
                Text("Replies from the student are not shown in the app; they see your message in their Telegram chat with the bot.",
                    style = MaterialTheme.typography.bodySmall, color = Brand.Slate400)
            }
        }
    }
    if (remind && next != null) {
        var marathi by remember { mutableStateOf(true) }
        val text = feeMessage(marathi, st.name, next.remaining, next.inst.dueOn, if (marathi) "विद्याधन अकॅडमी" else AppSettings.academyName)
        ModalBottomSheet({ remind = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SheetTitle("Send a fee reminder", "To ${st.name} · +91 ${st.mobile}")
                Segmented(listOf("mr" to "मराठी", "en" to "English"), if (marathi) "mr" else "en", { marathi = it == "mr" })
                MessageBubble(text, marathi)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrimaryButton("WhatsApp", { Contact.whatsapp(ctx, st.mobile, text); remind = false }, Modifier.weight(1.4f), icon = WhatsAppGlyph,
                        custom = Brush.linearGradient(listOf(Brand.WhatsApp, Brand.WhatsAppDark)))
                    SoftButton("Telegram", { app.adhyayandesk.telegram.TelegramBot.sendOrExplain(ctx, "s${st.id}", st.mobile, app.adhyayandesk.telegram.TelegramBot.esc(text)); remind = false }, Modifier.weight(1f), color = Color(0xFF0284C7), icon = TelegramPlane)
                }
                SoftButton("SMS", { Contact.sms(ctx, st.mobile, text); remind = false }, Modifier.fillMaxWidth(), color = Brand.Slate600, icon = Icons.Rounded.Sms)
                Text("The app opens with the message typed. You press send.", style = MaterialTheme.typography.bodySmall, color = Brand.Slate400)
            }
        }
    }
    if (leaving) {
        var reason by remember { mutableStateOf("Completed the course") }
        var date by remember { mutableLongStateOf(t) }
        ModalBottomSheet({ leaving = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetTitle("Move to former students", "${st.name}'s records and payments are kept")
                ChoicePills(listOf("Completed the course", "Left midway", "Selected in exam", "Other"), reason, { reason = it })
                DateField("Date", date, { date = it })
                if (balance > 0) Text("${rupees(balance)} is still unpaid. It stays visible under Former.", style = MaterialTheme.typography.bodySmall, color = Brand.Red600)
                PrimaryButton("Move to former", { vm.update(st.copy(leftOn = date, leftReason = reason)); leaving = false; onBack() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Check)
            }
        }
    }
    if (linking) {
        val free = members.filter { it.active && it.studentId == null }.sortedBy { if (it.mobile == st.mobile) 0 else 1 }
        ModalBottomSheet({ linking = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetTitle("Link an Abhyasika seat", "Pick ${st.name.substringBefore(' ')}'s seat. Seat fees stay on the Abhyasika page.")
                if (free.isEmpty()) Text("No Abhyasika member without a student. Add ${st.name.substringBefore(' ')} on the Abhyasika page first.", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                free.forEach { m ->
                    OptionRow(Icons.Rounded.EventSeat, Brand.Teal700, "${m.name} · Seat ${m.seatNo}", "+91 ${m.mobile}" + if (m.mobile == st.mobile) " · same mobile" else "") {
                        vm.link(m, st.id); linking = false
                    }
                }
            }
        }
    }
    if (refund) seat?.let { m ->
        ConfirmDialog("Refund ${rupees(m.deposit)} deposit?", "Records the deposit as returned to ${st.name} today.", "Refund", onConfirm = { vm.returnDeposit(m); refund = false }, onDismiss = { refund = false })
    }
    if (split) SplitSheet(leftToSplit(st.totalFee, plan, paid), paid, t, onSave = { rows -> vm.splitBalance(st, plan, paid, rows); split = false }) { split = false }
    if (resplit) ConfirmDialog("Split the rest equally?", "Paid installments stay. The ${rupees(balance)} still due is divided equally over the ${statuses.count { !it.fullyPaid }} unpaid installments, on their dates.",
        "Split", onConfirm = { vm.resplit(st, plan, paid); resplit = false }, onDismiss = { resplit = false })
    receiptFor?.let { p -> ReceiptActions(receiptOf(p), st.mobile, "s${st.id}", onDelete = { deletePay = p }, onDismiss = { receiptFor = null },
        next = if (p.id == latestPay?.id) next?.let { it.remaining to it.inst.dueOn } else null,
        fullyPaid = p.id == latestPay?.id && balance == 0L,
        onChangeNext = { a, d ->
            if (changeNextPlan(plan, paid, a, d) == null) android.widget.Toast.makeText(ctx, "That is more than the balance after this installment", android.widget.Toast.LENGTH_LONG).show()
            else vm.changeNext(st, plan, paid, a, d)
        }) }
    editPay?.let { p -> EditPaymentSheet(p, onSave = { vm.updatePayment(it); editPay = null }, onDelete = { editPay = null; deletePay = p }, onClose = { editPay = null }) }
    deletePay?.let { p -> ConfirmDialog("Delete this payment?", "${rupees(p.amount)} received on ${p.paidOn.asDate()} will be removed.", "Delete", danger = true,
        onConfirm = { vm.deletePayment(p); deletePay = null }, onDismiss = { deletePay = null }) }
    if (confirmDelete) DeletePersonDialog("Delete ${st.name}?", "This removes the student, their installments and payments. It cannot be undone.",
        app.adhyayandesk.telegram.TelegramBot.isLinked("s${st.id}"),
        onConfirm = { tg -> if (tg) app.adhyayandesk.telegram.TelegramBot.unlink("s${st.id}")
            Photos.delete(ctx, st.photo); Photos.delete(ctx, st.aadhaarPhoto); vm.delete(st); confirmDelete = false; onBack() }, onDismiss = { confirmDelete = false })
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
}

@Composable
private fun FeeLine(label: String, value: String, valueColor: Color = Brand.Slate800) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        Text(value, style = MaterialTheme.typography.labelLarge, color = valueColor)
    }
}

@Composable
private fun MoneyBox(label: String, value: String, fg: Color, bg: Color, action: String?, modifier: Modifier, onAction: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(bg).border(1.dp, fg.copy(alpha = 0.25f), RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = fg)
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Ink)
        Spacer(Modifier.weight(1f))
        if (action != null) Text(action, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White).border(1.dp, fg.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .clickable(onClick = onAction).padding(horizontal = 6.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = fg,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2)
    }
}

/** For each fully paid installment: the payment that completed it (payments fill installments in order). */
private fun paidDates(statuses: List<InstallmentStatus>, payments: List<StudentPayment>): Map<Int, StudentPayment> {
    val pays = payments.sortedWith(compareBy({ it.paidOn }, { it.id }))
    val out = mutableMapOf<Int, StudentPayment>()
    var need = 0L
    statuses.forEach { st ->
        need += st.inst.amount
        if (st.fullyPaid) {
            var cum = 0L
            pays.firstOrNull { cum += it.amount; cum >= need }?.let { out[st.inst.number] = it }
        }
    }
    return out
}

@Composable
private fun ScheduleRow(s: InstallmentStatus, paidBy: StudentPayment?, t: Long, onCollect: () -> Unit) {
    val i = s.inst
    val late = !s.fullyPaid && i.dueOn < t
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (s.fullyPaid) Brand.Green50.copy(alpha = 0.6f) else Color.White)
        .border(1.dp, if (s.fullyPaid) Brand.Green100 else if (late) Brand.Red100 else Brand.Line, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${i.label.ifBlank { "Inst ${i.number}" }} · ${rupees(i.amount)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            val lateFee = if (late && AppSettings.lateFeeOn) (t - i.dueOn) * AppSettings.lateFeePerDay else 0L
            Text(
                when {
                    s.fullyPaid -> "Paid on ${(paidBy?.paidOn ?: i.dueOn).asDate()}" + (paidBy?.mode?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                    s.partlyPaid -> "${rupees(s.covered)} paid · ${rupees(s.remaining)} left · due ${i.dueOn.asDate()}"
                    late -> "Overdue since ${i.dueOn.asDate()}" + if (lateFee > 0) " · late fee ${rupees(lateFee)}, not in balance" else ""
                    else -> "Due date: ${i.dueOn.asDate()}"
                },
                style = MaterialTheme.typography.bodySmall, color = when { s.fullyPaid -> Brand.Green700; late -> Brand.Red600; s.partlyPaid -> Brand.Amber700; else -> Brand.Slate500 })
        }
        if (s.fullyPaid) StatusChip("Paid ✓", Tone.Good, dot = false)
        else PillButton("Collect", onCollect, if (late) Brand.Red600 else Brand.Blue700)
    }
}

@Composable
private fun HeaderButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, color: Color, onClick: () -> Unit) {
    Box(Modifier.padding(start = 6.dp).size(36.dp).clip(CircleShape).background(Brand.Slate50).border(1.dp, Brand.Line, CircleShape).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, tint = color, modifier = Modifier.size(18.dp))
    }
}

/** Change a payment that was recorded: amount, date, mode or note. Delete is here too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPaymentSheet(p: StudentPayment, onSave: (StudentPayment) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    var amount by remember(p.id) { mutableStateOf(p.amount.toString()) }
    var mode by remember(p.id) { mutableStateOf(p.mode) }
    var date by remember(p.id) { mutableLongStateOf(p.paidOn) }
    var note by remember(p.id) { mutableStateOf(p.note) }
    val a = amount.toLongOrNull() ?: 0L
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle("Edit payment", "The balance, installments and reports update when you save")
            DigitsField("Amount received", amount, 8, { amount = it }, prefix = "₹ ")
            DateField("Date received", date, { date = it })
            Text("Paid by", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
            ModeChoice(mode) { mode = it }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, singleLine = true, shape = RoundedCornerShape(16.dp))
            PrimaryButton("Save changes", { onSave(p.copy(amount = a, paidOn = date, mode = mode, note = note.trim())) }, Modifier.fillMaxWidth(), enabled = a > 0, icon = Icons.Rounded.Check)
            SoftButton("Delete payment", onDelete, Modifier.fillMaxWidth(), color = Brand.Red600, icon = Icons.Rounded.DeleteOutline)
        }
    }
}

/** Split what is still to pay: equal (number of installments, first date, gap) or unequal (each amount and date). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SplitSheet(rest: Long, paidSoFar: Long, t: Long, onSave: (List<Pair<Long, Long>>) -> Unit, onClose: () -> Unit) {
    var unequal by remember { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(3) }
    var first by remember { mutableLongStateOf(LocalDate.ofEpochDay(t).plusMonths(1).toEpochDay()) }
    var gap by remember { mutableIntStateOf(1) }
    fun equalRows(): List<Pair<Long, Long>> {
        val each = rest / count; val extra = rest - each * count
        return (0 until count).map { i -> (each + if (i == 0) extra else 0L) to LocalDate.ofEpochDay(first).plusMonths((i * gap).toLong()).toEpochDay() }
    }
    // unequal starts from the equal split, to change as needed
    val rows = remember { mutableStateListOf<PlanRow>().apply { equalRows().forEach { add(PlanRow(it.first.toString(), it.second)) } } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle("Split the balance", "${rupees(paidSoFar)} already paid stays as it is · ${rupees(rest)} to split")
            Segmented(listOf("eq" to "Equal", "un" to "Unequal"), if (unequal) "un" else "eq", { unequal = it == "un" })
            if (!unequal) {
                Text("Number of installments", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(2, 3, 4, 5, 6, 9, 12).forEach { n -> Pick("$n", count == n) { count = n } }
                }
                DateField("First installment due", first, { first = it })
                Text("Then every", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3).forEach { g -> Pick(if (g == 1) "1 month" else "$g months", gap == g) { gap = g } }
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Slate50).border(1.dp, Brand.Line, RoundedCornerShape(14.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    equalRows().forEach { (a, d) ->
                        Row { Text(d.asDate(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Brand.Slate600)
                            Text(rupees(a), style = MaterialTheme.typography.titleSmall, color = Brand.Ink) }
                    }
                }
                PrimaryButton("Save installments", { onSave(equalRows()) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Check)
            } else {
                Text("Each installment: amount and due date", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                rows.toList().forEachIndexed { i, r ->
                    // amount and remove on one line, the due date full width under it (fits large text)
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Brand.Line, RoundedCornerShape(16.dp)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DigitsField("Installment ${i + 1}", r.amount, 7, { rows[i] = r.copy(amount = it) }, prefix = "₹ ", modifier = Modifier.weight(1f))
                            if (rows.size > 1) SmallIconButton(Icons.Rounded.Close, "Remove installment ${i + 1}", Brand.Slate500) { rows.removeAt(i) }
                        }
                        DateField("Due on", r.due, { rows[i] = r.copy(due = it) }, Modifier.fillMaxWidth())
                    }
                }
                SoftButton("Add installment", {
                    rows.add(PlanRow("", LocalDate.ofEpochDay(rows.lastOrNull()?.due ?: first).plusMonths(1).toEpochDay()))
                }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
                val left = rest - rows.sumOf { it.amount.toLongOrNull() ?: 0L }
                Text(when { left == 0L -> "Adds up to ${rupees(rest)} ✓"; left > 0 -> "${rupees(left)} still to assign"; else -> "${rupees(-left)} more than the balance" },
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (left == 0L) Brand.Green50 else Brand.Red50).padding(horizontal = 12.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.titleSmall, color = if (left == 0L) Brand.Green700 else Brand.Red600)
                PrimaryButton("Save installments", { onSave(rows.map { (it.amount.toLongOrNull() ?: 0L) to it.due }) }, Modifier.fillMaxWidth(),
                    enabled = left == 0L && rows.all { (it.amount.toLongOrNull() ?: 0L) > 0 }, icon = Icons.Rounded.Check)
            }
        }
    }
}

@Composable
private fun Pick(text: String, on: Boolean, onClick: () -> Unit) {
    Text(text, Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) Brand.Blue700 else Color.White)
        .border(1.dp, if (on) Brand.Blue700 else Brand.Line, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else Brand.Ink)
}


/** Filter chip text with the live count, e.g. "Fees due (26)". */
private fun chipLabel(c: String, current: List<StudentWithFees>, formerCount: Int): String = when (c) {
    "Former" -> if (formerCount > 0) "Former ($formerCount)" else c
    "Fees due" -> "Fees due (${current.count { it.dueNow > 0 }})"
    "Paid" -> "Paid (${current.count { it.totalFee > 0 && it.totalFee - it.paid <= 0 }})"
    else -> c
}


/**
 * What opens from the card's WhatsApp and Telegram buttons: who gets the message, the message itself (editable, Marathi or
 * English when a fee is due), and one send button. Nothing is sent until that button is pressed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardMessageSheet(s: StudentWithFees, channel: String, t: Long, warn: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasDue = s.nextDueAmount > 0 && s.nextDue != null
    var marathi by remember { mutableStateOf(true) }
    fun draft(mr: Boolean) = if (hasDue) feeMessage(mr, s.name, s.nextDueAmount, s.nextDue ?: t, if (mr) "विद्याधन अकॅडमी" else AppSettings.academyName) else ""
    var msg by remember { mutableStateOf(draft(true)) }
    var sending by remember { mutableStateOf(false) }
    val wa = channel == "wa"
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle(if (wa) "Send on WhatsApp" else "Send on Telegram", "To ${s.name} · +91 ${s.mobile}")
            if (warn != null) Text(warn, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Amber50).padding(12.dp), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Brand.Amber700)
            if (hasDue) Segmented(listOf("mr" to "मराठी", "en" to "English"), if (marathi) "mr" else "en", { marathi = it == "mr"; msg = draft(marathi) })
            Field(msg, { msg = it }, "Message", singleLine = false, minLines = 5)
            if (wa) PrimaryButton("Open WhatsApp", { Contact.whatsapp(ctx, s.mobile, msg.trim()); onClose() }, Modifier.fillMaxWidth(),
                enabled = msg.isNotBlank(), icon = WhatsAppGlyph, custom = Brush.linearGradient(listOf(Brand.WhatsApp, Brand.WhatsAppDark)))
            else PrimaryButton(if (sending) "Sending…" else "Send on Telegram", {
                sending = true
                scope.launch {
                    val ok = app.adhyayandesk.telegram.TelegramBot.sendLogged("s${s.id}", app.adhyayandesk.telegram.TelegramBot.esc(msg.trim()))
                    sending = false
                    android.widget.Toast.makeText(ctx, if (ok) "Sent on Telegram ✓" else "Could not send. Check the bot in Settings → Telegram bot.", android.widget.Toast.LENGTH_LONG).show()
                    if (ok) onClose()
                }
            }, Modifier.fillMaxWidth(), enabled = msg.isNotBlank() && !sending, icon = TelegramPlane,
                custom = Brush.linearGradient(listOf(Color(0xFF229ED9), Color(0xFF1C86BB))))
            Text(if (wa) "WhatsApp opens with this message typed. You press send." else "Your bot sends this to their Telegram chat.",
                style = MaterialTheme.typography.bodySmall, color = Brand.Slate400)
        }
    }
}
