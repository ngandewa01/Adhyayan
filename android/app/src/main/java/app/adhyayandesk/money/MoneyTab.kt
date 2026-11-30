package app.adhyayandesk.money

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.adhyayandesk.AppSettings
import app.adhyayandesk.data.*
import app.adhyayandesk.students.*
import app.adhyayandesk.ui.*
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Money for one month. Deposits are not income (they are returned), so they are shown separately. */
data class MonthMoney(
    val month: YearMonth, val studentFees: Long, val libraryFees: Long, val registration: Long,
    val depositsIn: Long, val depositsOut: Long, val expenses: Long, val byCategory: List<Pair<String, Long>>,
    /** Payments recorded in the app against the old khata (not the imported book). */
    val khataPayments: Long = 0,
) {
    val collected get() = studentFees + libraryFees + registration + khataPayments
    val profit get() = collected - expenses
}

private fun YearMonth.range() = atDay(1).toEpochDay()..atEndOfMonth().toEpochDay()

fun monthMoney(m: YearMonth, sp: List<StudentPayment>, lp: List<LibraryPayment>, ex: List<Expense>, kh: List<KhataEntry> = emptyList()): MonthMoney {
    val r = m.range()
    val l = lp.filter { it.paidOn in r }
    val e = ex.filter { it.spentOn in r }
    return MonthMoney(m, sp.filter { it.paidOn in r }.sumOf { it.amount }, l.filter { it.kind == "FEE" || it.kind == "BALANCE" }.sumOf { it.amount },
        l.filter { it.kind == "REGISTRATION" }.sumOf { it.amount }, l.filter { it.kind == "DEPOSIT" }.sumOf { it.amount },
        l.filter { it.kind == "DEPOSIT_RETURN" }.sumOf { it.amount }, e.sumOf { it.amount },
        e.groupBy { it.category }.map { (k, v) -> k to v.sumOf { it.amount } }.sortedByDescending { it.second },
        kh.filter { it.kind == "PAYMENT" && it.date in r }.sumOf { it.credit })
}

fun categoryIcon(c: String): Pair<ImageVector, Color> = when (c) {
    "Rent" -> Icons.Rounded.Apartment to Brand.Blue600
    "Electricity" -> Icons.Rounded.Bolt to Brand.Amber600
    "Salary" -> Icons.Rounded.Badge to Brand.Violet700
    "Internet" -> Icons.Rounded.Wifi to Brand.Teal700
    "Books & material" -> Icons.Rounded.MenuBook to Brand.Saffron600
    "Advertising" -> Icons.Rounded.Campaign to Color(0xFFE11D48)
    "Maintenance" -> Icons.Rounded.Build to Brand.Slate600
    else -> Icons.Rounded.Category to Brand.Slate500
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyTab(openNew: Boolean = false, onOpened: () -> Unit = {}, onGo: (app.adhyayandesk.home.Go, Long) -> Unit = { _, _ -> }, onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val scope = rememberCoroutineScope()
    val sp by db.students().allPayments().collectAsStateWithLifecycle(emptyList())
    val lp by db.library().allPayments().collectAsStateWithLifecycle(emptyList())
    val ex by db.expenses().all().collectAsStateWithLifecycle(emptyList())
    val enq by db.enquiries().all().collectAsStateWithLifecycle(emptyList())
    var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthText)
    var view by rememberSaveable { mutableStateOf("overview") }
    var edit by remember { mutableStateOf<Expense?>(null) }
    LaunchedEffect(openNew) { if (openNew) { view = "expenses"; edit = Expense(category = "", amount = 0, spentOn = today()); onOpened() } }
    val kh by db.khata().payments().collectAsStateWithLifecycle(emptyList())
    val students by db.students().students().collectAsStateWithLifecycle(emptyList())
    val members by db.library().members().collectAsStateWithLifecycle(emptyList())
    var period by rememberSaveable { mutableStateOf("month") }
    val cur = monthMoney(month, sp, lp, ex, kh)
    // the months in the chosen period: one month, the months of a year, or every month since the first record
    val periodMonths: List<YearMonth> = when (period) {
        "year" -> (1..12).map { YearMonth.of(month.year, it) }.filter { it <= YearMonth.now() }
        "all" -> {
            val first = listOfNotNull(sp.minOfOrNull { it.paidOn }, lp.minOfOrNull { it.paidOn }, ex.minOfOrNull { it.spentOn }, kh.minOfOrNull { it.date }).minOrNull()
            val start = first?.let { YearMonth.from(java.time.LocalDate.ofEpochDay(it)) } ?: YearMonth.now()
            generateSequence(start) { it.plusMonths(1) }.takeWhile { it <= YearMonth.now() }.toList()
        }
        else -> listOf(month)
    }
    val pm = periodMonths.map { monthMoney(it, sp, lp, ex, kh) }
    val pCollected = pm.sumOf { it.collected }
    val pSpent = pm.sumOf { it.expenses }
    val pProfit = pCollected - pSpent
    val last6 = (5 downTo 0).map { monthMoney(month.minusMonths(it.toLong()), sp, lp, ex, kh) }
    val monthLabel = month.format(DateTimeFormatter.ofPattern("MMMM yyyy"))

    val reportScope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    // one place for every report share: shows "Preparing", and says so if it fails instead of doing nothing
    fun share(block: suspend () -> Unit) = reportScope.launch {
        busy = true
        runCatching { block() }.onFailure { android.widget.Toast.makeText(ctx, "Could not make the report. Try again.", android.widget.Toast.LENGTH_LONG).show() }
        busy = false
    }
    HeroPage("Monthly reports", "Money in, out and profit", onBack = onBack, header = {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.11f)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50)),
            verticalAlignment = Alignment.CenterVertically) {
            if (period == "all") Text("All time", Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
            else {
                IconButton({ monthText = (if (period == "year") month.minusYears(1) else month.minusMonths(1)).toString() }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous", tint = Color.White) }
                Text(if (period == "year") "${month.year}" else monthLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
                val canNext = if (period == "year") month.year < YearMonth.now().year else month < YearMonth.now()
                IconButton({ if (canNext) monthText = (if (period == "year") month.plusYears(1) else month.plusMonths(1)).toString() }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next", tint = if (canNext) Color.White else Color.White.copy(alpha = 0.3f))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassStat(if (period == "all") "Collected*" else "Collected", rupees(pCollected), Modifier.weight(1f))
            GlassStat("Spent", rupees(pSpent), Modifier.weight(1f), valueColor = Brand.Saffron200)
            GlassStat(if (pProfit >= 0) "Profit" else "Loss", rupees(kotlin.math.abs(pProfit)), Modifier.weight(1f), valueColor = if (pProfit >= 0) Color(0xFF86EFAC) else Color(0xFFFCA5A5))
        }
    }) {
        Box(Modifier.fillMaxSize()) {
            Column {
                Segmented(listOf("month" to "Month", "year" to "Year", "all" to "All time"), period, { period = it; view = "overview" },
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp))
                if (period == "month") Segmented(listOf("overview" to "Report", "expenses" to "Expenses (${ex.count { it.spentOn in month.range() }})"), view, { view = it },
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp))
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (period != "month") {
                        // year: the 12 months; all time: one bar per year. Tap a bar to open it.
                        val now = YearMonth.now()
                        val bars = if (period == "year") (1..12).map { mo ->
                            val ym = YearMonth.of(month.year, mo)
                            val mm = if (ym <= now) monthMoney(ym, sp, lp, ex, kh) else null
                            BarPoint(ym.format(DateTimeFormatter.ofPattern("MMM")).take(1), mm?.collected ?: 0L, mm?.expenses ?: 0L)
                        } else pm.groupBy { it.month.year }.toSortedMap().map { (y, l) -> BarPoint("$y", l.sumOf { it.collected }, l.sumOf { it.expenses }) }
                        Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 8.dp).padding(18.dp)) {
                            Text(if (period == "year") "${month.year} · month by month" else "Year by year", style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
                            Row(Modifier.padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Dot(Brand.Blue600, "Collected"); Dot(Brand.Saffron500, "Spent")
                            }
                            BarChart(bars, -1) { i ->
                                if (period == "year") {
                                    val ym = YearMonth.of(month.year, i + 1)
                                    if (ym <= now) { monthText = ym.toString(); period = "month" }
                                } else {
                                    val y = bars[i].label.toInt()
                                    monthText = (if (y == now.year) now else YearMonth.of(y, 12)).toString(); period = "year"
                                }
                            }
                            Text(if (period == "year") "Tap a month to open its report." else "Tap a year to open it.", Modifier.padding(top = 8.dp),
                                style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                        }
                        PeriodCard(period, pm, busy, onOpen = { ym -> monthText = ym.toString(); view = "overview"; period = if (period == "year") "month" else "year" }) { share { sharePeriodReport(ctx, period, month.year) } }
                    }
                    else if (view == "overview") {
                        Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 8.dp).padding(18.dp)) {
                            Text("Last 6 months", style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
                            Row(Modifier.padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Dot(Brand.Blue600, "Collected"); Dot(Brand.Saffron500, "Spent")
                            }
                            BarChart(last6.map { BarPoint(it.month.format(DateTimeFormatter.ofPattern("MMM")), it.collected, it.expenses) },
                                last6.indexOfFirst { it.month == month }) { monthText = last6[it].month.toString() }
                            Text("Tap a month to open its report.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                        }
                        Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(18.dp)) {
                            Text("Money in · $monthLabel", style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
                            Spacer(Modifier.height(8.dp))
                            LegendLine(Brand.Blue600, "Course fees", rupees(cur.studentFees))
                            LegendLine(Brand.Teal500, "Library fees", rupees(cur.libraryFees))
                            LegendLine(Brand.Violet500, "Registration", rupees(cur.registration))
                            LegendLine(Brand.Saffron500, "Old book payments", rupees(cur.khataPayments))
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Brand.Line)
                            LegendLine(Brand.Green500, "Total collected", rupees(cur.collected))
                            if (cur.depositsIn + cur.depositsOut > 0) Text("Deposits are not income: ${rupees(cur.depositsIn)} received, ${rupees(cur.depositsOut)} returned.",
                                style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, modifier = Modifier.padding(top = 6.dp))
                            WhoPaid(month, sp, lp, kh, students, members, onGo)
                        }
                        Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Money out · ${rupees(cur.expenses)}", style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
                            if (cur.byCategory.isEmpty()) Text("No expenses noted this month.", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                            cur.byCategory.forEach { (c, a) ->
                                val (ic, col) = categoryIcon(c)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconTile(ic, col, 36.dp); Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row { Text(c, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Brand.Ink); Text(rupees(a), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold)) }
                                        Spacer(Modifier.height(4.dp))
                                        ProgressBar(a.toFloat() / cur.expenses, color = col, track = Brand.Line, height = 5.dp)
                                    }
                                }
                            }
                            val mEx = ex.filter { it.spentOn in month.range() }.sortedByDescending { it.spentOn }
                            if (mEx.isNotEmpty()) {
                                Column {
                                SubHead("Where it went · ${mEx.size} expense${if (mEx.size == 1) "" else "s"}")
                                mEx.forEachIndexed { i, e ->
                                    if (i > 0) HorizontalDivider(color = Brand.Line)
                                    val (ic, col) = categoryIcon(e.category)
                                    LineItem(ic, col, e.note.ifBlank { e.category }, listOfNotNull(e.category.takeIf { e.note.isNotBlank() }, e.spentOn.shortDay()).joinToString(" · "),
                                        rupees(e.amount), Brand.Saffron700) { edit = e }
                                }
                            }
                            }
                        }
                        val mEnq = enq.filter { it.createdOn in month.range() }
                        Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Enquiries · ${mEnq.size} · ${mEnq.count { it.status == "JOINED" }} joined", style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
                            if (mEnq.isEmpty()) Text("No enquiries this month.", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate500)
                            mEnq.groupBy { it.source.ifBlank { "Not noted" } }.toList().sortedByDescending { it.second.size }.forEach { (src, list) ->
                                Column {
                                    Row { Text(src, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                                        Text("${list.size} · ${list.count { it.status == "JOINED" }} joined", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500) }
                                    Spacer(Modifier.height(4.dp))
                                    ProgressBar(list.size.toFloat() / mEnq.size, color = Brand.Saffron500, track = Brand.Line, height = 5.dp)
                                }
                            }
                        }
                        PrimaryButton(if (busy) "Preparing report…" else "Share $monthLabel report (PDF)", { share { shareMonthlyReport(ctx, month) } }, Modifier.fillMaxWidth(), enabled = !busy, icon = Icons.Rounded.PictureAsPdf)
                    } else {
                        val list = ex.filter { it.spentOn in month.range() }
                        if (list.isEmpty()) EmptyState(Icons.Rounded.ReceiptLong, "No expenses in $monthLabel", "Note rent, electricity, salaries and more to see your profit.")
                        else Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 6.dp).padding(vertical = 6.dp)) {
                            list.forEachIndexed { i, e ->
                                if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp, end = 16.dp), color = Brand.Line)
                                val (ic, col) = categoryIcon(e.category)
                                Row(Modifier.fillMaxWidth().clickable { edit = e }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconTile(ic, col, 42.dp); Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(e.category, style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                                        Text(e.spentOn.asDate() + if (e.note.isNotBlank()) " · ${e.note}" else "", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, maxLines = 1)
                                    }
                                    Text("− " + rupees(e.amount), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Red600)
                                }
                            }
                        }
                    }
                }
            }
            if (view == "expenses") Fab("Add expense", Icons.Rounded.Add, { edit = Expense(category = "", amount = 0, spentOn = if (month == YearMonth.now()) today() else month.atDay(1).toEpochDay()) },
                Modifier.align(Alignment.BottomEnd).padding(20.dp))
        }
    }
    edit?.let { e ->
        var cat by remember { mutableStateOf(e.category) }
        var amount by remember { mutableStateOf(if (e.amount > 0) e.amount.toString() else "") }
        var date by remember { mutableLongStateOf(e.spentOn) }
        var note by remember { mutableStateOf(e.note) }
        var askDelete by remember { mutableStateOf(false) }
        ModalBottomSheet({ edit = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SheetTitle(if (e.id == 0L) "Add an expense" else "Edit expense")
                if (askDelete) ConfirmDialog("Delete this expense?", "", "Delete", danger = true,
                    onConfirm = { askDelete = false; scope.launch { db.expenses().delete(e) }; edit = null }, onDismiss = { askDelete = false })
                DigitsField("Amount", amount, 7, { amount = it }, prefix = "₹ ")
                Text("What for?", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                ChoicePills(AppSettings.expenseCategories, cat, { cat = it })
                DateField("Date", date, { date = it })
                Field(note, { note = it }, "Note (optional)", Icons.Rounded.EditNote)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (e.id != 0L) SoftButton("Delete", { askDelete = true }, Modifier.weight(1f), color = Brand.Red600, icon = Icons.Rounded.DeleteOutline)
                    PrimaryButton("Save", {
                        val n = e.copy(category = cat, amount = amount.toLong(), spentOn = date, note = note.trim())
                        scope.launch { if (e.id == 0L) db.expenses().insert(n) else db.expenses().update(n) }; edit = null
                    }, Modifier.weight(1.6f), enabled = cat.isNotBlank() && (amount.toLongOrNull() ?: 0) > 0, icon = Icons.Rounded.Check)
                }
            }
        }
    }
}

private data class PeriodLine(val label: String, val collected: Long, val spent: Long, val academy: Long, val abhyasika: Long, val open: YearMonth)

/** Year: each month of the year. All time: each year. Shows money in, money out and profit. */
@Composable
private fun PeriodCard(period: String, pm: List<MonthMoney>, busy: Boolean, onOpen: (YearMonth) -> Unit, onShare: () -> Unit) {
    // academy and Abhyasika revenue are shown on their own lines; the total still adds both
    val now = YearMonth.now()
    val lines = if (period == "year") pm.map { PeriodLine(it.month.format(DateTimeFormatter.ofPattern("MMMM")), it.collected, it.expenses, it.studentFees + it.khataPayments, it.libraryFees + it.registration, it.month) }
        else pm.groupBy { it.month.year }.toSortedMap().map { (y, l) -> PeriodLine("$y", l.sumOf { it.collected }, l.sumOf { it.expenses }, l.sumOf { it.studentFees + it.khataPayments }, l.sumOf { it.libraryFees + it.registration }, if (y == now.year) now else YearMonth.of(y, 12)) }
    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(24.dp), 8.dp).padding(18.dp)) {
        Text(if (period == "year") "Month by month" else "Year by year", style = MaterialTheme.typography.titleMedium, color = Brand.Ink)
        lines.reversed().forEachIndexed { i, ln ->
            if (i > 0) HorizontalDivider(color = Brand.Line)
            val p = ln.collected - ln.spent
            // the whole row opens that month (year view) or that year (all time)
            Row(Modifier.fillMaxWidth().clickable { onOpen(ln.open) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ln.label, style = MaterialTheme.typography.titleSmall, color = Brand.Ink)
                    Text("In ${rupees(ln.collected)} · Out ${rupees(ln.spent)}", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
                    Text("Academy ${rupees(ln.academy)} · Abhyasika ${rupees(ln.abhyasika)}", style = MaterialTheme.typography.labelSmall, color = Brand.Slate500)
                }
                Text(rupees(p), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = if (p >= 0) Brand.Green700 else Brand.Red600)
                Icon(Icons.Rounded.ChevronRight, null, tint = Brand.Slate400, modifier = Modifier.size(18.dp).padding(start = 2.dp))
            }
        }
        if (period == "all") Text("* Payments, counted in the month they were paid.", Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = Brand.Slate500)
        Spacer(Modifier.height(8.dp))
        PrimaryButton(if (busy) "Preparing report…" else if (period == "year") "Share ${pm.firstOrNull()?.month?.year ?: ""} report (PDF)" else "Share all-time report (PDF)", onShare,
            Modifier.fillMaxWidth(), enabled = !busy, icon = Icons.Rounded.PictureAsPdf)
    }
}

@Composable
private fun Dot(c: Color, t: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(c)); Spacer(Modifier.width(6.dp))
    Text(t, style = MaterialTheme.typography.labelMedium, color = Brand.Slate600)
}

@Composable
private fun BarChart(data: List<BarPoint>, selected: Int, onTap: (Int) -> Unit) {
    val max = (data.maxOfOrNull { maxOf(it.collected, it.spent) } ?: 0L).coerceAtLeast(1L)
    Column {
        Box(Modifier.fillMaxWidth().height(150.dp)) {
            Canvas(Modifier.matchParentSize()) {
                val slot = size.width / data.size
                val bw = slot * 0.26f
                for (k in 0..3) drawLine(Brand.Line, Offset(0f, size.height * k / 3f), Offset(size.width, size.height * k / 3f), 1f)
                data.forEachIndexed { i, b ->
                    val x = slot * i + slot / 2
                    val alpha = if (selected < 0 || i == selected) 1f else 0.45f
                    val h1 = size.height * b.collected / max
                    val h2 = size.height * b.spent / max
                    drawRoundRect(Brand.Blue600.copy(alpha = alpha), Offset(x - bw - 2f, size.height - h1), Size(bw, h1), CornerRadius(bw / 2, bw / 2))
                    drawRoundRect(Brand.Saffron500.copy(alpha = alpha), Offset(x + 2f, size.height - h2), Size(bw, h2), CornerRadius(bw / 2, bw / 2))
                }
            }
            // one tap area per bar
            Row(Modifier.matchParentSize()) { data.indices.forEach { i -> Box(Modifier.weight(1f).fillMaxHeight().clickable { onTap(i) }) } }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            data.forEachIndexed { i, b ->
                Text(b.label, Modifier.weight(1f).clickable { onTap(i) }, textAlign = TextAlign.Center, maxLines = 1,
                    style = MaterialTheme.typography.labelMedium, color = if (i == selected) Brand.Ink else Brand.Slate400)
            }
        }
    }
}

/** One bar: money in and out, with its label (month or year). */
private data class BarPoint(val label: String, val collected: Long, val spent: Long)

private fun Long.shortDay(): String = java.time.LocalDate.ofEpochDay(this).format(DateTimeFormatter.ofPattern("d MMM"))

@Composable
private fun SubHead(text: String) =
    Text(text.uppercase(), Modifier.padding(top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)

/** One line of the report: icon or initials, what, details, amount; tap to open. */
@Composable
private fun LineItem(icon: ImageVector?, color: Color, title: String, sub: String, amount: String, amountColor: Color, initials: String = "", onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.12f)), Alignment.Center) {
            if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            else Text(initials, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold,
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toSp() }), color = color, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Brand.Ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, maxLines = 2)
        }
        Spacer(Modifier.width(8.dp))
        Text(amount, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = amountColor, maxLines = 1, softWrap = false)
    }
}

private data class Paid(val kind: String, val name: String, val what: String, val day: Long, val mode: String, val amount: Long, val go: app.adhyayandesk.home.Go?, val id: Long)

/** Every payment counted in the month's "collected", newest first, with filters and Show all. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhoPaid(month: YearMonth, sp: List<StudentPayment>, lp: List<LibraryPayment>, kh: List<KhataEntry>,
                    students: List<Student>, members: List<LibraryMember>, onGo: (app.adhyayandesk.home.Go, Long) -> Unit) {
    val r = month.range()
    val all = remember(month, sp, lp, kh, students, members) {
        val sById = students.associateBy { it.id }; val mById = members.associateBy { it.id }
        buildList {
            sp.filter { it.paidOn in r }.forEach { p ->
                val s = sById[p.studentId]
                add(Paid("c", s?.name ?: "Student (removed)", "Course fee" + (s?.course?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), p.paidOn, p.mode, p.amount, if (s != null) app.adhyayandesk.home.Go.Student else null, p.studentId))
            }
            lp.filter { it.paidOn in r && (it.kind == "FEE" || it.kind == "BALANCE" || it.kind == "REGISTRATION") }.forEach { p ->
                val m = mById[p.memberId]
                add(Paid(if (p.kind == "REGISTRATION") "r" else "l", m?.name ?: "Member (removed)", if (p.kind != "REGISTRATION") "Abhyasika" + (m?.let { " · seat ${it.seatNo}" } ?: "") else "Registration",
                    p.paidOn, p.mode, p.amount, if (m != null) app.adhyayandesk.home.Go.Member else null, p.memberId))
            }
            kh.filter { it.kind == "PAYMENT" && it.date in r }.forEach { k -> add(Paid("c", k.name, "Old book payment", k.date, "", k.credit, null, 0)) }
        }.sortedByDescending { it.day }
    }
    if (all.isEmpty()) return
    var filter by rememberSaveable(month.toString()) { mutableStateOf("all") }
    var showAll by rememberSaveable(month.toString()) { mutableStateOf(false) }
    val shown = all.filter { filter == "all" || it.kind == filter }
    SubHead("Who paid · ${all.size} payment${if (all.size == 1) "" else "s"}")
    FlowRow(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("all" to "All", "c" to "Course", "l" to "Abhyasika", "r" to "Registration").filter { (k, _) -> k == "all" || all.any { it.kind == k } }.forEach { (k, l) ->
            val on = filter == k
            Text(l, Modifier.clip(RoundedCornerShape(50)).background(if (on) Brand.Blue100 else Color.White).border(1.dp, if (on) Brand.Blue700.copy(alpha = 0.4f) else Brand.Line, RoundedCornerShape(50))
                .clickable { filter = k }.padding(horizontal = 11.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, color = if (on) Brand.Blue700 else Brand.Slate600, maxLines = 1)
        }
    }
    (if (showAll) shown else shown.take(5)).forEachIndexed { i, p ->
        if (i > 0) HorizontalDivider(color = Brand.Line)
        val color = when (p.kind) { "l" -> Brand.Green700; "r" -> Brand.Violet700; else -> Brand.Blue700 }
        LineItem(null, color, p.name, listOf(p.what, p.day.shortDay()).plus(listOfNotNull(p.mode.ifBlank { null })).joinToString(" · "), rupees(p.amount), Brand.Ink,
            initials = p.name.split(" ").filter { it.firstOrNull()?.isLetter() == true }.take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" },
            onClick = p.go?.let { g -> { onGo(g, p.id) } })
    }
    if (shown.size > 5) {
        HorizontalDivider(color = Brand.Line)
        Text(if (showAll) "Show less" else "Show all ${shown.size} ›", Modifier.fillMaxWidth().clickable { showAll = !showAll }.padding(top = 10.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelLarge, color = Brand.Blue700, textAlign = TextAlign.Center)
    }
}
