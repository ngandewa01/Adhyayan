package app.adhyayandesk.library

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.adhyayandesk.AppSettings
import app.adhyayandesk.data.*
import app.adhyayandesk.students.*
import app.adhyayandesk.ui.*
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = AppDb.get(app).library()
    val members = dao.members().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val rooms = dao.rooms().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val plans = dao.plans().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun member(id: Long) = dao.member(id)
    fun payments(id: Long) = dao.payments(id)
    fun deletePayment(p: app.adhyayandesk.data.LibraryPayment) = viewModelScope.launch { dao.deletePayment(p) }
    fun updatePayment(p: LibraryPayment) = viewModelScope.launch { dao.updatePayment(p) }
    fun seatHistory(seat: Int) = dao.seatHistory(seat)
    fun add(m: LibraryMember, pays: List<LibraryPayment>, onSaved: (Long) -> Unit = {}) = viewModelScope.launch { onSaved(dao.addMember(m, pays)) }
    fun update(m: LibraryMember, onSaved: (Long) -> Unit = {}) = viewModelScope.launch { dao.updateMember(m); onSaved(m.id) }

    fun delete(m: LibraryMember) = viewModelScope.launch { dao.deleteMember(m) }
    fun addRoom(r: LibraryRoom, onSaved: (Long) -> Unit = {}) = viewModelScope.launch { onSaved(dao.insertRoom(r)) }
    fun saveRoom(r: LibraryRoom) = viewModelScope.launch { if (r.id == 0L) dao.insertRoom(r) else dao.updateRoom(r) }
    fun deleteRoom(r: LibraryRoom) = viewModelScope.launch { dao.deleteRoom(r) }
    fun savePlan(p: MemberPlan) = viewModelScope.launch { if (p.id == 0L) dao.insertPlan(p) else dao.updatePlan(p) }
    fun deletePlan(p: MemberPlan) = viewModelScope.launch { dao.deletePlan(p) }
    fun pay(m: LibraryMember, kind: String, amount: Long, mode: String, onSaved: (LibraryPayment) -> Unit = {}) = viewModelScope.launch {
        val p = LibraryPayment(memberId = m.id, kind = kind, amount = amount, paidOn = today(), mode = mode)
        onSaved(p.copy(id = dao.pay(m, p)))
    }
}

private sealed interface Screen {
    data object Main : Screen
    data class Form(val seat: Int, val id: Long = 0) : Screen
    data class Detail(val id: Long, val renew: Boolean = false) : Screen
    data object Plans : Screen
}

fun lockerLabel(m: LibraryMember) = when { !m.hasLocker -> ""; m.lockerNo == "-" -> "Locker"; else -> "Locker ${m.lockerNo}" }

/** The "Member left" warning: what stays unpaid (balance, overdue fee) and the deposit still to return. */
fun memberLeftText(m: LibraryMember, t: Long): String {
    val lines = mutableListOf("${m.name} moves to Past members. Their records are kept.")
    pendingOf(m, t).takeIf { it > 0 }?.let { lines += "${rupees(it)} is still unpaid." }
    if (m.validTill < t) lines += "Monthly fee is due. Paid till ${m.validTill.asDate()}."
    if (m.depositPaid && m.depositReturnedOn == null && m.deposit > 0) lines += "The deposit of ${rupees(m.deposit)} has not been returned yet. Return it first if needed."
    return lines.joinToString(" ")
}

fun kindLabel(k: String) = when (k) {
    "FEE" -> "Monthly fee"; "BALANCE" -> "Balance collected"; "DEPOSIT" -> "Deposit received"; "REGISTRATION" -> "Registration fee"
    "DEPOSIT_RETURN" -> "Deposit returned"; else -> k
}

/** WhatsApp reminder for a member: the fee when it is due, otherwise the balance. */
/** How to reach a member on Telegram: their own link, or the link of the student they are (a student who pressed Start on the bot). Null if neither. */
fun telegramKeyOf(m: LibraryMember): String? {
    val bot = app.adhyayandesk.telegram.TelegramBot
    if (bot.isLinked("m${m.id}")) return "m${m.id}"
    return m.studentId?.let { "s$it" }?.takeIf { bot.isLinked(it) }
}

fun libraryReminder(m: LibraryMember, t: Long): String {
    val amount = pendingOf(m, t).takeIf { it > 0 } ?: m.monthlyFee
    // past the paid-till date the amount is everything pending (several months), so it is "pending since", not "monthly fee due on"
    val key = if (m.validTill < t) "libraryLate" else "library"
    return app.adhyayandesk.Templates.fill(key, true, mapOf("name" to m.name, "amount" to rupees(amount), "date" to m.validTill.asDate(), "seat" to "${m.seatNo}"))
}

@Composable
fun LibraryTab(
    openSeats: Boolean = false, openNew: Boolean = false, openId: Long = 0, startFilter: MemberFilter = MemberFilter.All,
    onOpened: () -> Unit = {}, vm: LibraryViewModel = viewModel(),
) {
    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
    var memberFilter by rememberSaveable { mutableStateOf(MemberFilter.All) }
    var seats by rememberSaveable { mutableStateOf(false) } // the list of names opens first; the room plan is one tap away
    LaunchedEffect(openSeats) { if (openSeats) { seats = true; screen = Screen.Main; onOpened() } }
    LaunchedEffect(openNew, openId, startFilter) { if (openNew || openId > 0 || startFilter != MemberFilter.All) seats = false }
    val switcher: @Composable () -> Unit = {
        Spacer(Modifier.height(14.dp))
        Segmented(listOf("list" to "Members", "plan" to "Room plan"), if (seats) "plan" else "list", { seats = it == "plan" }, Modifier.fillMaxWidth())
    }
    LaunchedEffect(startFilter) { if (startFilter != MemberFilter.All) memberFilter = startFilter }
    val members by vm.members.collectAsStateWithLifecycle()
    LaunchedEffect(openNew, openId, startFilter) {
        if (openNew) {
            val taken = members.filter { it.active }.map { it.seatNo }.toSet()
            val rooms = AppDb.get(vm.getApplication<Application>()).library().roomsNow()
            screen = Screen.Form(allSeats(rooms, AppSettings.seatCount).firstOrNull { it !in taken } ?: 0); onOpened()
        }
        else if (openId > 0) { screen = Screen.Detail(openId); onOpened() }
        else if (startFilter != MemberFilter.All) { screen = Screen.Main; onOpened() }
    }
    BackHandler(enabled = screen != Screen.Main) { screen = (screen as? Screen.Form)?.takeIf { it.id != 0L }?.let { Screen.Detail(it.id) } ?: Screen.Main }
    AnimatedContent(screen, transitionSpec = {
        if (targetState == Screen.Main) (slideInHorizontally { -it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { it / 5 } + fadeOut())
        else (slideInHorizontally { it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 5 } + fadeOut())
    }, label = "lib") { s ->
        when (s) {
            Screen.Main -> if (seats) RoomPlanPage(vm, { screen = Screen.Form(it) }, { screen = Screen.Detail(it) }, onMembers = { seats = false }, onRenew = { screen = Screen.Detail(it, renew = true) })
            else MembersPage(vm, memberFilter, { memberFilter = it }, onAdd = {
                val taken = members.filter { it.active }.map { it.seatNo }.toSet()
                screen = Screen.Form(allSeats(vm.rooms.value, AppSettings.seatCount).firstOrNull { it !in taken } ?: 0)
            }, onOpen = { screen = Screen.Detail(it) }, onRenew = { screen = Screen.Detail(it, renew = true) }, onPlans = { screen = Screen.Plans }, switcher = switcher)
            Screen.Plans -> PlansPage(vm) { screen = Screen.Main }
            is Screen.Form -> MemberForm(vm, s.seat, s.id, onCancel = { screen = if (s.id == 0L) Screen.Main else Screen.Detail(s.id) }, onSaved = { screen = Screen.Detail(it) })
            is Screen.Detail -> MemberDetail(vm, s.id, startRenew = s.renew, onBack = { screen = Screen.Main }, onOpen = { screen = Screen.Detail(it) }, onEdit = { screen = Screen.Form(0, s.id) })
        }
    }
}

@Composable
private fun SeatBadge(n: Int, size: androidx.compose.ui.unit.Dp, due: Boolean, icon: String, locker: Boolean = false) {
    Column(
        Modifier.size(size).clip(RoundedCornerShape(22.dp)).background(if (due) Brush.linearGradient(listOf(Brand.Red500, Brand.Red700)) else PrimaryBrush),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        SeatIcon(icon, Color.White.copy(alpha = 0.9f), 20.dp, badgeBg = if (due) Brand.Red600 else Brand.Blue700, locker = locker)
        Text("SEAT $n", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Color.White)
    }
}

@Composable
private fun MemberForm(vm: LibraryViewModel, startSeat: Int, id: Long, onCancel: () -> Unit, onSaved: (Long) -> Unit) {
    val ctx = LocalContext.current
    val members by vm.members.collectAsStateWithLifecycle()
    val rooms by vm.rooms.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    val editing = id != 0L
    var existing by remember { mutableStateOf<LibraryMember?>(null) }
    val formScope = rememberCoroutineScope()
    var linkedStudent by remember { mutableStateOf<Student?>(null) } // the academy student this member is linked to, if any
    var pendingSync by remember { mutableStateOf<PendingSync?>(null) } // "update the linked student too?"
    var dateAsk by remember { mutableStateOf<DateAsk?>(null) } // "recount the dues from the new joining date?"
    var paidFees by remember { mutableStateOf(0L) } // all fee and balance money received from this member
    LaunchedEffect(id) {
        if (id != 0L) paidFees = AppDb.get(ctx).library().paymentsNow(id).filter { it.kind == "FEE" || it.kind == "BALANCE" }.sumOf { it.amount }
    }
    LaunchedEffect(existing?.studentId) {
        val sid = existing?.studentId
        linkedStudent = if (sid == null) null else AppDb.get(ctx).students().allStudents().firstOrNull { it.id == sid }
    }
    var name by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var aadhaar by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf<Long?>(null) }
    var photo by remember { mutableStateOf("") }
    var aadhaarPhoto by remember { mutableStateOf("") }
    var viewPhoto by remember { mutableStateOf<String?>(null) }
    var seat by remember { mutableStateOf(if (startSeat > 0) startSeat.toString() else "") }
    var type by remember { mutableStateOf("") }
    var fee by remember { mutableStateOf("") }
    var deposit by remember { mutableStateOf("0") }
    var locker by remember { mutableStateOf(false) }
    var lockerNo by remember { mutableStateOf("") }
    var lockerFee by remember { mutableStateOf(AppSettings.lockerFee.toString()) }
    var joined by remember { mutableLongStateOf(today()) }
    var mode by remember { mutableStateOf("Cash") }
    var optName by remember { mutableStateOf("1 month") }
    var received by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(!editing) }
    LaunchedEffect(id) {
        if (editing) AppDb.get(ctx).library().memberNow(id)?.let { m ->
            existing = m; name = m.name; mobile = m.mobile; aadhaar = m.aadhaar; dob = m.dob; photo = m.photo; aadhaarPhoto = m.aadhaarPhoto
            seat = m.seatNo.toString(); type = kindOfMember(m); fee = (m.monthlyFee - m.lockerFee).toString(); deposit = m.deposit.toString(); joined = m.joinedOn
            locker = m.hasLocker; lockerNo = if (m.lockerNo == "-") "" else m.lockerNo; lockerFee = m.lockerFee.toString(); loaded = true
        }
    }
    val seatN = seat.toIntOrNull() ?: 0
    // new members: the seat's own type is taken when the seat changes; when editing, only a changed seat does
    LaunchedEffect(seatN, loaded) {
        if (loaded && (!editing || seatN != existing?.seatNo)) type = AppSettings.seatKind(seatN)
    }
    val taken = members.any { it.active && it.seatNo == seatN && it.id != id }
    val lockerTaken = locker && lockerNo.isNotBlank() && members.any { it.active && it.id != id && it.lockerNo == lockerNo }
    val base = fee.toLongOrNull() ?: 0; val lf = if (locker) lockerFee.toLongOrNull() ?: 0 else 0
    val d = (deposit.toLongOrNull() ?: 0) + if (locker && !editing) AppSettings.lockerDeposit.toLong() else 0
    val monthly = base + lf
    val options = renewOptions(monthly, plans, locker)
    val chosen = options.firstOrNull { it.name == optName } ?: options.first()
    LaunchedEffect(chosen.price) { received = chosen.price.toString() }
    val receivedAmt = received.toLongOrNull() ?: 0
    val depPaid = d > 0; val feePaid = receivedAmt > 0 // an amount typed in means it is collected
    val collectingNow = (if (depPaid) d else 0) + (if (feePaid) receivedAmt else 0)
    val seatSet = allSeats(rooms, AppSettings.seatCount).toSet()
    val seatOk = seatN in seatSet || (editing && seatN > 0 && seatN == existing?.seatNo) // an old seat outside the rooms can be kept
    val noSuchSeat = seatN > 0 && !seatOk
    val valid = loaded && name.isNotBlank() && mobile.length == 10 && (aadhaar.isEmpty() || aadhaar.length == 12) && seatOk && !taken && !lockerTaken && base > 0
    val photoPicker = rememberPhotoPicker("Member photo", photo.isNotBlank(), { photo = it }, { photo = "" })
    val aadhaarPicker = rememberPhotoPicker("Aadhaar card photo", aadhaarPhoto.isNotBlank(), { aadhaarPhoto = it }, { aadhaarPhoto = "" })
    var step by rememberSaveable { mutableIntStateOf(0) }
    val totalSteps = if (editing) 2 else 3
    val detailsOk = loaded && name.isNotBlank() && mobile.length == 10 && (aadhaar.isEmpty() || aadhaar.length == 12)
    val seatStepOk = seatOk && !taken && !lockerTaken && base > 0
    BackHandler(enabled = step > 0) { step-- }
    HideBottomNav()
    HeroPage(if (editing) "Edit member" else "New member", null, onBack = if (step > 0) ({ step -= 1 }) else onCancel) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.height(4.dp))
            StepDots(step, totalSteps)
            if (step == 0) {
            PhotoAvatarEdit(name, photo, photoPicker.open)
            FormCard("Member details", Icons.Rounded.Person, Brand.Teal700) {
                Field(name, { name = it }, "Full name", Icons.Rounded.Person)
                PhoneField(mobile, { mobile = it }, onName = { if (name.isBlank()) name = it },
                    supporting = if (mobile.isNotEmpty() && mobile.length < 10) "Enter all 10 digits" else null, isError = mobile.isNotEmpty() && mobile.length < 10)
                DigitsField("Aadhaar number", aadhaar, 12, { aadhaar = it }, Icons.Rounded.CreditCard,
                    supporting = if (aadhaar.isNotEmpty() && aadhaar.length < 12) "Enter all 12 digits" else "Kept only on this phone", isError = aadhaar.isNotEmpty() && aadhaar.length < 12)
                DocPhoto("Aadhaar card photo", aadhaarPhoto, aadhaarPicker.open) { viewPhoto = aadhaarPhoto }
                DateField("Joining date", joined, { joined = it })
                OptionalDateField("Date of birth (optional)", dob, { dob = it })
            }
            }
            if (step == 1) {
            FormCard("Seat and locker", Icons.Rounded.EventSeat) {
                DigitsField(if (rooms.isEmpty()) "Seat number (1 – ${AppSettings.seatCount})" else "Seat number", seat, 3, { seat = it }, Icons.Rounded.Tag,
                    supporting = when {
                        taken -> "Seat $seatN is already taken"
                        noSuchSeat -> "There is no seat $seatN" + if (rooms.isNotEmpty()) " in your rooms" else ""
                        else -> listOfNotNull(roomOf(seatN, rooms)?.name).joinToString(" · ").replaceFirstChar { it.uppercase() }
                    }, isError = taken || noSuchSeat)
                ChoicePills(SEAT_KINDS, type, { k -> type = k; if (seatN > 0) AppSettings.setSeatKind(seatN, k) })
                DigitsField("Monthly fee", fee, 6, { fee = it }, prefix = "₹ ", supporting = if (base == 0L) "Enter the monthly fee" else null)
                HorizontalDivider(color = Brand.Line)
                SwitchRow("Locker", "+${rupees(AppSettings.lockerFee.toLong())}/month" + if (AppSettings.lockerDeposit > 0) " · ${rupees(AppSettings.lockerDeposit.toLong())} key deposit" else "", locker) { locker = it }
                if (locker) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(lockerNo, { lockerNo = it.take(6) }, "Locker no.", Icons.Rounded.Lock, Modifier.weight(1f),
                        supporting = if (lockerTaken) "Already given to someone" else null, isError = lockerTaken)
                    DigitsField("Locker fee", lockerFee, 5, { lockerFee = it }, prefix = "₹ ", modifier = Modifier.weight(1f))
                }
            }
            }
            if (step == 2 && !editing) FormCard("Collected today", Icons.Rounded.Payments, Brand.Saffron600) {
                DigitsField("Deposit", deposit, 6, { deposit = it }, prefix = "₹ ")
                DigitsField("Advance", received, 6, { received = it }, prefix = "₹ ",
                    supporting = if (receivedAmt < chosen.price) "${rupees(chosen.price - receivedAmt)} will show as balance" else null,
                    isError = receivedAmt > chosen.price)
                if (collectingNow > 0) { Text("Paid by", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500); ModeChoice(mode) { mode = it } }
                if (listOf(depPaid, feePaid).count { it } > 1) {
                    HorizontalDivider(color = Brand.Line)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Total collecting now", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Brand.Slate600)
                        Text(rupees(collectingNow), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Green700)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        BottomBar {
            if (step > 0) SoftButton("Back", { step-- }, Modifier.weight(1f), color = Brand.Slate600)
            else SoftButton("Cancel", onCancel, Modifier.weight(1f), color = Brand.Slate600)
            if (step < totalSteps - 1) PrimaryButton("Next", { step++ }, Modifier.weight(1.6f), enabled = if (step == 0) detailsOk else seatStepOk, icon = Icons.AutoMirrored.Rounded.ArrowForward)
            else PrimaryButton(if (editing) "Save changes" else "Add member", {
                val lockerValue = if (!locker) "" else lockerNo.trim().ifBlank { "-" }
                val old = existing
                if (old != null) {
                    val base = old.copy(name = name.trim(), mobile = mobile, aadhaar = aadhaar, seatNo = seatN, seatType = type, monthlyFee = monthly,
                        deposit = d, joinedOn = joined, dob = dob, photo = photo, aadhaarPhoto = aadhaarPhoto, lockerNo = lockerValue, lockerFee = lf)
                    // a member linked to an academy student: shared details changed here are offered to the student too
                    fun finish(updated: LibraryMember) {
                        val st = linkedStudent
                        val lines = if (st != null) sharedChangeLines(old.shared(), updated.shared(), st.shared()) else emptyList()
                        if (st != null && lines.isNotEmpty()) pendingSync = PendingSync("student", lines,
                            both = {
                                vm.update(updated, onSaved)
                                formScope.launch { AppDb.get(ctx).students().update(st.takeShared(old.shared(), updated.shared())) }
                            },
                            onlyHere = { vm.update(updated, onSaved) })
                        else vm.update(updated, onSaved)
                    }
                    if (joined != old.joinedOn && monthly > 0) {
                        // a new joining date: the dues are counted again from it, the money received clearing the oldest month first
                        val re = renewPlan(joined, 0L, paidFees, monthly)
                        val recounted = base.copy(validTill = re.validTill, balance = re.balance)
                        dateAsk = DateAsk(re.validTill, pendingOf(recounted, today(), monthly), overdueMonths(re.validTill, today()), onYes = { finish(recounted) }, onNo = { finish(base) })
                    } else finish(base)
                } else {
                    val pays = buildList {
                        if (depPaid && d > 0) add(LibraryPayment(memberId = 0, kind = "DEPOSIT", amount = d, paidOn = today(), mode = mode))
                        if (feePaid && receivedAmt > 0) add(LibraryPayment(memberId = 0, kind = "FEE", amount = receivedAmt, paidOn = today(), mode = mode))
                    }
                    // a part payment leaves the first month unpaid, with the rest as its balance; a full one covers the plan months
                    val partialFirst = feePaid && receivedAmt < chosen.price
                    val till = if (feePaid && !partialFirst) LocalDate.ofEpochDay(joined).plusMonths(chosen.months.toLong()).toEpochDay() else joined
                    vm.add(LibraryMember(name = name.trim(), mobile = mobile, aadhaar = aadhaar, seatNo = seatN, seatType = type, monthlyFee = monthly,
                        deposit = d, depositPaid = depPaid && d > 0, joinedOn = joined, validTill = till, dob = dob, photo = photo, aadhaarPhoto = aadhaarPhoto,
                        lockerNo = lockerValue, lockerFee = lf, balance = if (partialFirst) chosen.price - receivedAmt else 0,
                        planName = if (feePaid) chosen.name else ""), pays, onSaved)
                }
            }, Modifier.weight(1.6f), enabled = valid && !(feePaid && !editing && receivedAmt > chosen.price), icon = Icons.Rounded.Check)
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
    pendingSync?.let { p -> SyncPrompt(p) { pendingSync = null } }
    dateAsk?.let { a ->
        AlertDialog({ dateAsk = null }, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
            title = { Text("Joining date changed") },
            text = {
                Text("Dues are counted again from the new date, oldest month first, using the ${rupees(paidFees)} received.\n\nPaid till ${a.paidTill.asDate()}" +
                    if (a.pending > 0) "\nPending ${rupees(a.pending)} (${monthsLabel(a.months)})" else "\nNothing pending", color = Brand.Slate500)
            },
            confirmButton = { TextButton({ a.onYes(); dateAsk = null }) { Text("Count again", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ a.onNo(); dateAsk = null }) { Text("Keep paid till", color = Brand.Slate500) } })
    }
}

/** The answer waiting after a joining-date change: what the dues would be, and what to save for each choice. */
private class DateAsk(val paidTill: Long, val pending: Long, val months: Int, val onYes: () -> Unit, val onNo: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MemberDetail(vm: LibraryViewModel, id: Long, startRenew: Boolean = false, onBack: () -> Unit, onOpen: (Long) -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    val mm by remember(id) { vm.member(id) }.collectAsStateWithLifecycle(null)
    val pays by remember(id) { vm.payments(id) }.collectAsStateWithLifecycle(emptyList())
    var deletePay by remember { mutableStateOf<app.adhyayandesk.data.LibraryPayment?>(null) }
    var editPay by remember { mutableStateOf<LibraryPayment?>(null) } // a payment whose date or amount is being corrected
    val rooms by vm.rooms.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    var vacate by remember { mutableStateOf(false) }
    var collect by remember { mutableStateOf<String?>(if (startRenew) "FEE" else null) } // FEE, BALANCE, DEPOSIT or DEPOSIT_RETURN
    var saved by remember { mutableStateOf<LibraryPayment?>(null) }
    var viewPhoto by remember { mutableStateOf<String?>(null) }
    var ledgerMode by rememberSaveable(id) { mutableStateOf("All") } // shows where the money came in: All, Cash, UPI, Card...
    var newestFirst by rememberSaveable(id) { mutableStateOf(true) }
    val history by remember(mm?.seatNo) { vm.seatHistory(mm?.seatNo ?: 0) }.collectAsStateWithLifecycle(emptyList())
    var receiptFor by remember { mutableStateOf<LibraryPayment?>(null) }
    var tgSheet by remember { mutableStateOf(false) } // the Telegram message, shown before it is sent
    // the early return comes after every remember above, so the hooks run in the same order on every composition
    val m = mm ?: return
    val t = today()
    val due = m.validTill < t
    val icon = iconOfKind(kindOfMember(m))
    val fee = m.monthlyFee
    // deleting the latest monthly fee may also undo that renewal: the paid-till date goes back (see undoTo below)
    deletePay?.let { p ->
        val latestFee = p.kind == "FEE" && pays.filter { it.kind == "FEE" }.maxWithOrNull(compareBy({ it.paidOn }, { it.id }))?.id == p.id
        // undo only for the latest full renewal that can be reversed exactly (paidTillBefore), with no balance owed;
        // partial and collect-first payments are not undone, they are only removed. Fees are per month now (no plans),
        // so the monthly fee saved by the renewal is the price per period; a mismatch gives null and no undo.
        val undoTo = if (latestFee && m.balance == 0L)
            paidTillBefore(m.validTill, p.paidOn, p.amount, fee, 1)?.takeIf { pays.count { it.kind == "FEE" } > 1 && it >= m.joinedOn }
        else null
        ConfirmDialog(if (undoTo != null) "Undo this renewal?" else "Delete this payment?",
            if (undoTo != null) "${rupees(p.amount)} on ${p.paidOn.asDate()} is removed, and fee paid up to goes back from ${m.validTill.asDate()} to ${undoTo.asDate()}."
            else "${rupees(p.amount)} on ${p.paidOn.asDate()} will be removed from the records. The paid-till date does not change.",
            if (undoTo != null) "Undo renewal" else "Delete", danger = true,
            onConfirm = {
                vm.deletePayment(p)
                if (undoTo != null) vm.update(m.copy(validTill = undoTo))
                deletePay = null
            }, onDismiss = { deletePay = null })
    }
    HideBottomNav()
    val remindText = libraryReminder(m, t)
    val tgKey = telegramKeyOf(m)
    if (tgSheet && tgKey != null) TelegramPreviewSheet("To ${m.name} · +91 ${m.mobile}", remindText,
        { text -> app.adhyayandesk.telegram.TelegramBot.sendOrExplain(ctx, tgKey, m.mobile, app.adhyayandesk.telegram.TelegramBot.esc(text)) }, { tgSheet = false },
        warning = app.adhyayandesk.telegram.SentLog.reminderToday(tgKey)?.let { "Already sent today at ${app.adhyayandesk.telegram.SentLog.timeOf(it.at)}. Send again only if needed." })

    fun receipt(p: LibraryPayment) { receiptFor = p }
    fun receiptOf(p: LibraryPayment) = (ReceiptData(
        "${AppSettings.receiptPrefix}-L${p.id.toString().padStart(5, '0')}", p.paidOn,
        if (p.kind == "DEPOSIT_RETURN") "DEPOSIT REFUND" else "ABHYASIKA RECEIPT", m.name,
        listOf("Mobile" to "+91 ${m.mobile}", "Seat" to listOfNotNull("${m.seatNo}", roomOf(m.seatNo, rooms)?.name, m.seatType.ifBlank { null }).joinToString(" · "), "For" to kindLabel(p.kind), "Payment mode" to p.mode.ifBlank { "—" }),
        p.amount, if (p.kind == "FEE") listOfNotNull("Valid up to" to m.validTill.asDate(), m.planName.takeIf { it.isNotBlank() }?.let { "Plan" to it },
            m.balance.takeIf { it > 0 }?.let { "Balance left" to rupees(it) }) else emptyList(),
        forText = "${kindLabel(p.kind)} · seat ${m.seatNo}" + (roomOf(m.seatNo, rooms)?.name?.let { " · $it" } ?: ""), forSub = p.mode))
    receiptFor?.let { p -> ReceiptActions(receiptOf(p), m.mobile, m.studentId?.takeIf { !app.adhyayandesk.telegram.TelegramBot.isLinked("m${m.id}") }?.let { "s$it" } ?: "m${m.id}",
        onDelete = { deletePay = p }, onDismiss = { receiptFor = null }) }

    Column(Modifier.fillMaxSize().background(Brand.Bg)) {
        ProfileHero(m.name, onBack,
            badge = {
                Box {
                    Box(Modifier.clickable(enabled = m.photo.isNotBlank()) { viewPhoto = m.photo }) { Avatar(m.name, 64.dp, ring = true, photo = m.photo) }
                    Box(Modifier.align(Alignment.BottomEnd).offset(x = 10.dp).clip(RoundedCornerShape(12.dp)).background(if (due && m.active) Brand.Red600 else Brand.Saffron600)
                        .border(2.dp, Color.White, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text("Seat ${m.seatNo}", style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }
                }
            },
            chips = { roomOf(m.seatNo, rooms)?.let { GlassChip(it.name, Icons.Rounded.MeetingRoom) }; if (m.seatType.isNotBlank()) GlassChip(m.seatType, Icons.Rounded.EventSeat); if (m.hasLocker) GlassChip(lockerLabel(m), Icons.Rounded.Lock); GlassChip("Since ${shortDate(m.joinedOn)}", Icons.Rounded.CalendarMonth) },
            topActions = { GlassIconButton(Icons.Rounded.Edit, "Edit", onEdit); GlassIconButton(Icons.Rounded.DeleteOutline, "Delete", { confirm = true }) },
            actions = {
                RoundAction(Icons.Rounded.Call, "Call", Brand.Blue600, { Contact.call(ctx, m.mobile) }, glass = true, modifier = Modifier.padding(horizontal = 12.dp), size = 44.dp)
                RoundAction(WhatsAppGlyph, if (m.active && memberStatus(m, t) != SeatStatus.Active) "Send reminder" else "WhatsApp", Brand.WhatsApp,
                    { if (m.active && memberStatus(m, t) != SeatStatus.Active) Contact.whatsapp(ctx, m.mobile, remindText) else Contact.whatsapp(ctx, m.mobile) }, glass = true, modifier = Modifier.padding(horizontal = 12.dp), size = 44.dp)
                // Telegram: through the member's own link, or the link of the student they are
                if (tgKey != null) RoundAction(TelegramPlane, "Telegram", Brand.Blue700, { tgSheet = true }, glass = true, modifier = Modifier.padding(horizontal = 12.dp), size = 44.dp)
            })
        Sheet {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Spacer(Modifier.height(4.dp))
                Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 8.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SeatBadge(m.seatNo, 64.dp, due && m.active, icon, m.hasLocker)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (!m.active) "Left on" else if (due) "Monthly fee was due" else if (m.validTill == t) "Monthly fee due today" else "Fee paid up to", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
                            Text((if (!m.active) m.leftOn ?: m.validTill else m.validTill).asDate(), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = if (due && m.active) Brand.Red600 else Brand.Ink)
                        }
                        when {
                            !m.active -> StatusChip("Left", Tone.Neutral)
                            due -> StatusChip("${t - m.validTill}d late", Tone.Bad)
                            m.validTill == t -> StatusChip("Due today", Tone.Warn)
                            m.validTill - t <= ENDING_DAYS -> StatusChip("${m.validTill - t} days left", Tone.Warn)
                            else -> StatusChip("${m.validTill - t} days left", Tone.Good)
                        }
                    }
                    if (m.active) {
                        val months = plans.firstOrNull { it.name == m.planName }?.months ?: 1
                        val start = LocalDate.ofEpochDay(m.validTill).minusMonths(months.toLong()).toEpochDay()
                        ProgressBar(if (due) 1f else ((t - start).toFloat() / (m.validTill - start).coerceAtLeast(1)).coerceIn(0f, 1f), color = if (due) Brand.Red500 else Brand.Teal500, track = Brand.Line, height = 8.dp)
                        // pending due: the months overdue (oldest first) and what is left on a part-paid month; one Renew clears them in that order
                        val pend = pendingOf(m, t)
                        Text("${rupees(pend)} pending", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = if (pend > 0) Brand.Red600 else Brand.Green700)
                        val overdue = overdueMonths(m.validTill, t)
                        if (overdue > 0) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(overdue) { i ->
                                val month = LocalDate.ofEpochDay(m.validTill).plusMonths(i.toLong())
                                val amt = if (i == 0 && m.balance > 0) m.balance else m.monthlyFee
                                val part = i == 0 && m.balance > 0 // the first month, only partly paid
                                Text("${month.format(java.time.format.DateTimeFormatter.ofPattern("MMM"))} · ${rupees(amt)}",
                                    Modifier.clip(RoundedCornerShape(50)).background(if (part) Color(0xFFFFF6E5) else Color(0xFFFDECEA)).padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelLarge, color = if (part) Brand.Saffron700 else Brand.Red600, maxLines = 1, softWrap = false)
                            }
                        }
                        PrimaryButton(if (pend > 0) "Renew ${rupees(pend)}" else "Renew ${rupees(m.monthlyFee)}", { collect = "FEE" }, Modifier.fillMaxWidth(), accent = true, icon = Icons.Rounded.Autorenew)
                    }
                }
                Row(Modifier.fillMaxWidth().softCard(RoundedCornerShape(20.dp), 4.dp).padding(vertical = 12.dp, horizontal = 8.dp)) {
                    listOf(
                        "FEES PAID" to rupees(pays.filter { it.kind == "FEE" || it.kind == "BALANCE" }.sumOf { it.amount }),
                        "PAID TILL" to m.validTill.asDate(),
                        "MONTHLY" to rupees(fee)
                    ).forEachIndexed { i, (label, value) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = Brand.Slate500)
                            Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (i < 2) Box(Modifier.width(1.dp).height(30.dp).background(Brand.Line).align(Alignment.CenterVertically))
                    }
                }
                if (m.deposit > 0 || m.depositPaid) Row(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.Savings, Brand.Violet700, 46.dp, filled = true)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Deposit · ${rupees(m.deposit)}", style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
                        Text(when { m.depositReturnedOn != null -> "Returned on ${m.depositReturnedOn.asDate()}"; m.depositPaid -> "Held by the library"; else -> "Not received yet" },
                            style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    }
                    if (m.active && !m.depositPaid && m.deposit > 0) PillButton("Take deposit", { collect = "DEPOSIT" }, Brand.Violet700)
                    else if (m.depositPaid && m.depositReturnedOn == null) PillButton("Refund deposit", { collect = "DEPOSIT_RETURN" }, Brand.Slate600)
                    else if (m.depositReturnedOn != null) StatusChip("Returned", Tone.Good)
                }
                Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    InfoRow(Icons.Rounded.Phone, "Mobile", "+91 ${m.mobile}", trailing = { CopyButton(m.mobile) })
                    if (m.dob != null) { HorizontalDivider(color = Brand.Line); InfoRow(Icons.Rounded.Cake, "Birthday", LocalDate.ofEpochDay(m.dob).format(java.time.format.DateTimeFormatter.ofPattern("dd MMMM yyyy"))) }
                    HorizontalDivider(color = Brand.Line)
                    InfoRow(Icons.Rounded.CreditCard, "Aadhaar", if (m.aadhaar.isBlank()) "Not added" else maskAadhaar(m.aadhaar))
                    if (m.aadhaarPhoto.isNotBlank()) { DocPhoto("Aadhaar card photo", m.aadhaarPhoto, {}) { viewPhoto = m.aadhaarPhoto }; Spacer(Modifier.height(8.dp)) }
                    HorizontalDivider(color = Brand.Line)
                    InfoRow(Icons.Rounded.Loyalty, "Plan", m.planName.ifBlank { "Monthly" } + if (m.balance > 0) " · ${rupees(m.balance)} balance" else "")
                    HorizontalDivider(color = Brand.Line)
                    InfoRow(Icons.Rounded.CurrencyRupee, "Monthly fee", rupees(m.monthlyFee) + if (m.hasLocker && m.lockerFee > 0) " (seat ${rupees(m.monthlyFee - m.lockerFee)} + locker ${rupees(m.lockerFee)})" else "")
                    if (m.hasLocker) { HorizontalDivider(color = Brand.Line); InfoRow(Icons.Rounded.Lock, "Locker", if (m.lockerNo == "-") "Yes (number not noted)" else "Locker no. ${m.lockerNo}") }
                }
                SectionHeader("Payment history")
                if (pays.isEmpty()) Text("No payments recorded yet.", color = Brand.Slate500)
                else {
                    val modes = pays.map { it.mode.ifBlank { "—" } }.distinct()
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LedgerChip("All (${pays.size})", ledgerMode == "All") { ledgerMode = "All" }
                        modes.forEach { md -> LedgerChip("$md (${pays.count { it.mode.ifBlank { "—" } == md }})", ledgerMode == md) { ledgerMode = md } }
                        LedgerChip(if (newestFirst) "Newest ↓" else "Oldest ↑", false) { newestFirst = !newestFirst }
                    }
                    val shown = pays.filter { ledgerMode == "All" || it.mode.ifBlank { "—" } == ledgerMode }
                        .sortedWith(compareBy({ it.paidOn }, { it.id }))
                        .let { if (newestFirst) it.reversed() else it }
                    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(vertical = 6.dp)) {
                        shown.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp, end = 16.dp), color = Brand.Line)
                        val out = p.kind == "DEPOSIT_RETURN"
                        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconTile(when (p.kind) { "FEE", "BALANCE" -> Icons.Rounded.CalendarMonth; "DEPOSIT", "DEPOSIT_RETURN" -> Icons.Rounded.Savings; else -> Icons.Rounded.HowToReg },
                                    if (out) Brand.Red600 else Brand.Green600, 36.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(kindLabel(p.kind), style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                                    Text(p.paidOn.asDate() + if (p.mode.isNotBlank()) " · ${p.mode}" else "", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                                }
                                Spacer(Modifier.width(8.dp))
                                Text((if (out) "− " else "+ ") + rupees(p.amount), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = if (out) Brand.Red600 else Brand.Green700, maxLines = 1, softWrap = false)
                            }
                            // both actions on one line, starting under the payment title; delete sits at the end of the same line
                            Row(Modifier.padding(start = 48.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                PayAction("WhatsApp", WhatsAppGlyph, Brand.WhatsAppDark, Color(0xFFE7F6F3)) { whatsappReceipt(ctx, receiptOf(p), m.mobile) }
                                Spacer(Modifier.width(8.dp))
                                PayAction("Receipt", Icons.Rounded.ReceiptLong, Brand.Blue600, Color(0xFFEFF6FF)) { receiptFor = p }
                                Spacer(Modifier.weight(1f))
                                SmallIconButton(Icons.Rounded.Edit, "Edit payment", Brand.Slate500) { editPay = p }
                                SmallIconButton(Icons.Rounded.DeleteOutline, "Delete payment", Brand.Slate500) { deletePay = p }
                            }
                        }
                    }
                    }
                }
                NotesSection("MEMBER", m.id)
                SoftButton("Admission form (PDF)", {
                    shareAdmissionForm(ctx, AdmissionDoc("ABHYASIKA ADMISSION", "${AppSettings.receiptPrefix}-LA${m.id.toString().padStart(4, '0')}", m.joinedOn,
                        m.name, m.mobile, m.photo, listOfNotNull("Seat ${m.seatNo}", m.seatType.ifBlank { null }, if (m.hasLocker) lockerLabel(m) else null, "Joined ${m.joinedOn.asDate()}"),
                        m.dob, m.aadhaar, "", "", "", "FEES",
                        listOf(Triple("Monthly fee", rupees(fee), ""),
                            Triple("Refundable deposit", rupees(m.deposit), if (m.depositPaid && m.depositReturnedOn == null && m.deposit > 0) "HELD" else ""))))
                }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Description)
                SeatHistory(history, onOpen, excludeId = m.id)
                if (m.active) SoftButton("Member left", { vacate = true }, Modifier.fillMaxWidth(), color = Brand.Red600, icon = Icons.AutoMirrored.Rounded.Logout)
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    collect?.let { kind ->
        var mode by remember { mutableStateOf("Cash") }
        // the locker switch (on when the member has a locker) and the seat choice (saved on the seat at once, as on the floor plan)
        var lockerOn by remember { mutableStateOf(m.hasLocker) }
        var lockerFeeText by remember { mutableStateOf(AppSettings.lockerFee.toString()) } // locker fee / month, shown when the locker is on
        val seatKindAtOpen = remember { AppSettings.seatKind(m.seatNo) } // the seat's kind before this sheet changes it
        var seatKindNow by remember { mutableStateOf(seatKindAtOpen) }
        var seatFeeText by remember { mutableStateOf((m.monthlyFee - m.lockerFee).toString()) } // seat fee, shown when the seat becomes extra leg room
        val legroomNew = seatKindNow == LEGROOM_KIND && seatKindAtOpen != LEGROOM_KIND
        // m.monthlyFee already includes the locker fee (see the admission form), so the seat part is what is left without it
        val seatPart = if (legroomNew) seatFeeText.toLongOrNull() ?: 0L else m.monthlyFee - m.lockerFee
        val lockerPart = if (lockerOn) lockerFeeText.toLongOrNull() ?: 0L else 0L
        val feesTyped = (!lockerOn || lockerPart > 0L) && (!legroomNew || seatPart > 0L)
        val perMonth = seatPart + lockerPart
        // FEE: everything pending now (see pendingOf); a member with nothing pending renews one month ahead at perMonth
        val pendingNow = if (kind == "FEE") pendingOf(m, t, perMonth) else 0L
        val periods = overdueMonths(m.validTill, t)
        val full = when (kind) { "FEE" -> if (pendingNow > 0) pendingNow else perMonth; "BALANCE" -> m.balance; else -> m.deposit }
        val owed = full
        // the member after a renewal (full or part): planName is no longer set; locker and seat choices are saved.
        // Locker off: lockerFee is kept, and monthlyFee = seat part + kept locker fee (so the next seat part is right).
        fun renewed(validTill: Long, balance: Long): LibraryMember {
            val newLockerFee = if (lockerOn) lockerPart else m.lockerFee
            return m.copy(validTill = validTill, planName = "", balance = balance, seatType = seatKindNow,
                monthlyFee = seatPart + newLockerFee, lockerFee = newLockerFee,
                lockerNo = if (lockerOn) m.lockerNo.ifBlank { "-" } else m.lockerNo)
        }
        var received by remember(kind, owed) { mutableStateOf(owed.toString()) }
        val typed = kind == "FEE" || kind == "BALANCE"
        val amount = if (typed) received.toLongOrNull() ?: 0 else full
        // where the amount received leaves the member: the paid-till date moves month by month, oldest first (see renewPlan)
        val plan = renewPlan(m.validTill, m.balance, amount, perMonth)
        val till = plan.validTill
        ModalBottomSheet({ collect = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SheetTitle(when (kind) { "FEE" -> "Renew membership"; "BALANCE" -> "Collect balance"; "DEPOSIT" -> "Receive deposit"; else -> "Return deposit" },
                    when (kind) { "FEE" -> "Seat ${m.seatNo} · valid till ${till.asDate()}"; "BALANCE" -> "${rupees(m.balance)} still to pay"; else -> "${rupees(full)} · ${m.name}" })
                if (kind == "FEE") {
                    SwitchRow("Locker", if (AppSettings.lockerFee > 0) "+${rupees(AppSettings.lockerFee.toLong())}/month" else null, lockerOn) { lockerOn = it }
                    if (lockerOn) DigitsField("Locker fee / month", lockerFeeText, 5, { lockerFeeText = it }, prefix = "₹ ")
                    Text("Seat", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                    ChoicePills(SEAT_KINDS, seatKindNow, { k -> seatKindNow = k; AppSettings.setSeatKind(m.seatNo, k) })
                    if (legroomNew) DigitsField("Monthly fee", seatFeeText, 6, { seatFeeText = it }, prefix = "₹ ")
                    Text(if (pendingNow > 0) "Pending ${rupees(pendingNow)} · ${monthsLabel(periods)}" else "Nothing pending. Next month: ${rupees(perMonth)}",
                        style = MaterialTheme.typography.bodyMedium, color = Brand.Ink)
                }
                if (typed) DigitsField("Amount received", received, 6, { received = it }, prefix = "₹ ",
                    supporting = when { amount > owed -> "More than ${rupees(owed)}"; amount < owed -> "${rupees(owed - amount)} will stay due"; else -> "Full amount" },
                    isError = amount > owed)
                if (kind == "FEE" && amount in 1..owed) {
                    // the preview is the prompt: which months this amount clears, and what stays due
                    val names = (0 until plan.cleared).map { i -> LocalDate.ofEpochDay(m.validTill).plusMonths(i.toLong()).format(java.time.format.DateTimeFormatter.ofPattern("MMM")) }
                    val left = pendingOf(plan.validTill, plan.balance, t, perMonth)
                    Text((if (names.isNotEmpty()) "Clears ${names.joinToString(", ")}. " else "Clears no full month. ") +
                        (if (plan.balance > 0) "${LocalDate.ofEpochDay(plan.validTill).format(java.time.format.DateTimeFormatter.ofPattern("MMM"))} ${rupees(plan.balance)} still due. " else "") +
                        (if (left == 0L) "All paid." else "Pending after: ${rupees(left)}."),
                        style = MaterialTheme.typography.bodyMedium, color = Brand.Violet700)
                }
                Text(if (kind == "DEPOSIT_RETURN") "Returned by" else "Paid by", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                ModeChoice(mode) { mode = it }
                PrimaryButton("Confirm ${rupees(amount)}", {
                    if (kind == "FEE") {
                        vm.pay(renewed(plan.validTill, plan.balance), "FEE", amount, mode) { saved = it }
                    } else {
                        val updated = when (kind) {
                            "BALANCE" -> m.copy(balance = (m.balance - amount).coerceAtLeast(0))
                            "DEPOSIT" -> m.copy(depositPaid = true)
                            else -> m.copy(depositReturnedOn = t)
                        }
                        vm.pay(updated, kind, amount, mode) { saved = it }
                    }
                    collect = null
                }, Modifier.fillMaxWidth(), enabled = (!typed || amount in 1..owed) && (kind != "FEE" || feesTyped), accent = kind == "FEE", icon = Icons.Rounded.Check)
            }
        }
    }
    // corrects the date and amount of a payment already recorded; paid-till date and balance are not changed here
    editPay?.let { p ->
        var paidDay by remember(p.id) { mutableStateOf(p.paidOn) }
        var amountText by remember(p.id) { mutableStateOf(p.amount.toString()) }
        val newAmount = amountText.toLongOrNull() ?: 0L
        ModalBottomSheet({ editPay = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SheetTitle(kindLabel(p.kind), "Correct the date or amount")
                DateField("Paid on", paidDay, { paidDay = it })
                DigitsField("Amount", amountText, 6, { amountText = it }, prefix = "₹ ", isError = newAmount <= 0L)
                PrimaryButton("Save", {
                    vm.updatePayment(p.copy(paidOn = paidDay, amount = newAmount))
                    editPay = null
                }, Modifier.fillMaxWidth(), enabled = newAmount > 0L, icon = Icons.Rounded.Check)
            }
        }
    }
    saved?.let { p ->
        AlertDialog({ saved = null }, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
            icon = { IconTile(Icons.Rounded.CheckCircle, Brand.Green600, 52.dp, filled = true) },
            title = { Text("${kindLabel(p.kind)} · ${rupees(p.amount)}") },
            text = { Text("Share a receipt with ${m.name}?", color = Brand.Slate500) },
            confirmButton = { TextButton({ receipt(p); saved = null }) { Text("Share receipt", fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ saved = null }) { Text("Not now") } })
    }
    if (vacate) ConfirmDialog("Member left from seat ${m.seatNo}?", memberLeftText(m, t),
        "Member left", onConfirm = { vm.update(m.copy(active = false, leftOn = t)); vacate = false; onBack() }, onDismiss = { vacate = false })
    if (confirm) DeletePersonDialog("Delete ${m.name}?", "All their payment records are deleted too. To keep records, use “Member left” instead.",
        app.adhyayandesk.telegram.TelegramBot.isLinked("m${m.id}"),
        onConfirm = { tg -> if (tg) app.adhyayandesk.telegram.TelegramBot.unlink("m${m.id}")
            Photos.delete(ctx, m.photo); Photos.delete(ctx, m.aadhaarPhoto); vm.delete(m); confirm = false; onBack() }, onDismiss = { confirm = false })
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
}


@Composable
private fun LedgerChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(text, Modifier.clip(RoundedCornerShape(50)).background(if (selected) Brand.Teal700 else Color.White)
        .border(1.dp, if (selected) Brand.Teal700 else Brand.Line, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else Brand.Slate600)
}

@Composable
private fun PayAction(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, fg: Color, bg: Color, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, softWrap = false)
    }
}

/** Three dots: where you are in the add-member form. */
@Composable
private fun StepDots(step: Int, total: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        repeat(total) { i ->
            Box(Modifier.padding(horizontal = 4.dp).size(if (i == step) 10.dp else 8.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (i <= step) Brand.Teal700 else Brand.Line))
        }
    }
}
