package app.adhyayandesk.home

import app.adhyayandesk.library.pendingOf
import app.adhyayandesk.library.renewPlan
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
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
import app.adhyayandesk.students.*
import app.adhyayandesk.ui.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter


/** Birthday wish in Marathi or English (one at a time, a switch), which the owner can change, sent by Telegram or WhatsApp. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WishSheet(b: Bday, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val first = b.name.substringBefore(' ')
    var marathi by remember(b) { mutableStateOf(true) }
    fun draft(mr: Boolean) = if (mr) birthdayWish(b.name) else app.adhyayandesk.Templates.fill("birthday", false, mapOf("name" to first))
    var text by remember(b) { mutableStateOf(draft(true)) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 18.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(Brand.Saffron500), Alignment.Center) { Icon(Icons.Rounded.Cake, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Send birthday wishes", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Brand.Ink)
                    Text("${b.name} · ${b.what}", style = MaterialTheme.typography.bodySmall, color = Brand.Slate500, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Segmented(listOf("mr" to "मराठी", "en" to "English"), if (marathi) "mr" else "en", { marathi = it == "mr"; text = draft(marathi) }, Modifier.fillMaxWidth())
            Text("You can change the wish before sending", style = MaterialTheme.typography.labelLarge, color = Brand.Slate600)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 5, shape = RoundedCornerShape(16.dp), textStyle = MaterialTheme.typography.bodyMedium,
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Brand.Saffron50, focusedContainerColor = Color.White, focusedBorderColor = Brand.Saffron500, unfocusedBorderColor = Brand.Line))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Brand.TelegramDark).clickable { app.adhyayandesk.telegram.TelegramBot.sendOrExplain(ctx, b.key, b.mobile, app.adhyayandesk.telegram.TelegramBot.esc(text)); onClose() }.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(TelegramPlane, null, tint = Color.White, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text("Send via Telegram", style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                }
                Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Brand.Green600).clickable { Contact.whatsapp(ctx, b.mobile, text); onClose() }.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(WhatsAppGlyph, null, tint = Color.White, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text("Send via WhatsApp", style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                }
            }
        }
    }
}

/**
 * "+ Fee": everyone who owes money, each with a Collect button.
 * Students pay their next instalment; Abhyasika members pay their balance, or renew for one month.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickCollectSheet(students: List<StudentWithFees>, members: List<LibraryMember>, t: Long, onStudent: (Long) -> Unit = {}, onMember: (Long) -> Unit = {}, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("Cash") }
    var tab by rememberSaveable { mutableStateOf("acad") } // academy and Abhyasika are separate lists and totals
    val done = remember { mutableStateMapOf<String, Long>() }
    // a payment is only recorded after the owner confirms the name, instalment, mode and amount
    var confirm by remember { mutableStateOf<CollectItem?>(null) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        val waiting = confirm
        if (waiting != null) PaymentConfirm(waiting, mode, onBack = { confirm = null }) { amt ->
            confirm = null
            scope.launch { waiting.record(amt, mode); done[waiting.key] = amt }
        } else Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetTitle("Quick collect", "Tap Collect only when the money is in your hand")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("acad" to "Academy · ${students.size}", "lib" to "Abhyasika · ${members.size}").forEach { (k, l) ->
                    Text(l, Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (tab == k) Brand.Blue700 else Brand.Slate50)
                        .clickable { tab = k }.padding(vertical = 9.dp), style = MaterialTheme.typography.labelLarge,
                        color = if (tab == k) Color.White else Brand.Slate600, textAlign = TextAlign.Center)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Cash", "UPI", "Bank").forEach { m ->
                    Text(m, Modifier.clip(RoundedCornerShape(50)).background(if (mode == m) Brand.Blue700 else Brand.Slate50)
                        .border(1.dp, if (mode == m) Brand.Blue700 else Brand.Line, RoundedCornerShape(50)).clickable { mode = m }.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge, color = if (mode == m) Color.White else Brand.Slate600)
                }
            }
            if (tab == "acad") {
                if (students.isEmpty()) Text("No academy fees due right now ✓", style = MaterialTheme.typography.bodyLarge, color = Brand.Slate500)
                students.forEach { s ->
                    val key = "s${s.id}"
                    val due = s.nextDue ?: t
                    val late = due < t
                    val remind = feeMessage(true, s.name, s.nextDueAmount, due, AppSettings.academyName)
                    CollectRow(s.name, "Instalment ${if (late) "overdue since" else "due"} ${shortDate(due)}", s.nextDueAmount, late, done[key],
                        onOpen = { onClose(); onStudent(s.id) },
                        onRemind = { Contact.whatsapp(ctx, s.mobile, remind) }) {
                        confirm = CollectItem(key, s.name, "Instalment ${if (late) "overdue since" else "due"} ${shortDate(due)}", s.nextDueAmount, s.mobile, false) { amt, md ->
                            db.students().insertPayment(StudentPayment(studentId = s.id, amount = amt, paidOn = t, mode = md)).also { pid ->
                                app.adhyayandesk.telegram.TelegramBot.studentPaid(ctx, s.id, amt, md, pid)
                            }
                        }
                    }
                }
            } else {
                if (members.isEmpty()) Text("Nobody owes anything right now ✓", style = MaterialTheme.typography.bodyLarge, color = Brand.Slate500)
                members.forEach { m ->
                    val key = "m${m.id}"
                    val renew = m.validTill <= t + ENDING_DAYS
                    val pend = pendingOf(m, t)
                    val full = pend.takeIf { it > 0 } ?: if (renew) m.monthlyFee else 0L
                    val detail = if (pend > 0) "Pending due" + " · paid till ${shortDate(m.validTill)}" else "Renew 1 month · ends ${shortDate(m.validTill)}"
                    CollectRow("${m.name} · Seat ${m.seatNo}", detail, full, m.validTill < t, done[key],
                        onOpen = { onClose(); onMember(m.id) },
                        onRemind = { Contact.whatsapp(ctx, m.mobile, libraryReminder(m, t)) }) {
                        confirm = CollectItem(key, "${m.name} · Seat ${m.seatNo}", detail, full, m.mobile, true) { amt, md ->
                            // oldest month first, same as the member page (see renewPlan)
                            val plan = renewPlan(m.validTill, m.balance, amt, m.monthlyFee)
                            val updated = m.copy(validTill = plan.validTill, balance = plan.balance)
                            db.library().pay(updated, LibraryPayment(memberId = m.id, kind = "FEE", amount = amt, paidOn = t, mode = md))
                            0L
                        }
                    }
                }
            }
        }
    }
}

/** Step 2 of Quick collect: the owner checks the name, instalment, mode and amount, then records it. */
@Composable
internal fun PaymentConfirm(item: CollectItem, mode: String, onBack: () -> Unit, onRecord: (Long) -> Unit) {
    var amountText by remember(item.key) { mutableStateOf(item.amount.toString()) }
    val amt = amountText.toLongOrNull() ?: 0L
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetTitle("Confirm payment", item.name)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.Slate50).border(1.dp, Brand.Line, RoundedCornerShape(16.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.detail, style = MaterialTheme.typography.bodyMedium, color = Brand.Slate600)
            Text("Paid by $mode", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate600)
        }
        DigitsField("Amount received", amountText, 7, { amountText = it }, prefix = "₹ ",
            supporting = when { amt > item.amount -> "More than ${rupees(item.amount)}"; amt < item.amount -> "${rupees(item.amount - amt)} will stay due"; else -> "Full amount" },
            isError = amt > item.amount)
        PrimaryButton("Yes, record ${rupees(amt)} for ${item.name.substringBefore(" ·")}", { onRecord(amt) }, Modifier.fillMaxWidth(),
            enabled = amt in 1..item.amount, icon = Icons.Rounded.Check,
            custom = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Brand.Green600, Brand.Green700)))
        SoftButton("Cancel", onBack, Modifier.fillMaxWidth(), color = Brand.Slate600)
    }
}

/** One Quick collect payment waiting for the owner's confirmation. */
internal class CollectItem(val key: String, val name: String, val detail: String, val amount: Long, val mobile: String, val isMember: Boolean,
                          val record: suspend (Long, String) -> Long)

@Composable
internal fun CollectRow(name: String, detail: String, amount: Long, late: Boolean, collected: Long?, onOpen: () -> Unit = {},
                       onRemind: () -> Unit, onCollect: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Brand.Line, RoundedCornerShape(16.dp)).padding(12.dp)) {
        // tap the name to open the student or member
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
            Text(name, style = MaterialTheme.typography.titleSmall, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = if (late) Brand.Red600 else Brand.Slate500, maxLines = 2)
            Text(rupees(amount), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Saffron600)
        }
        Spacer(Modifier.height(10.dp))
        if (collected != null) StatusChip("Recorded ✓ ${rupees(collected)}", Tone.Good)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton("Remind", onRemind, Modifier.weight(1f), color = Brand.Blue700, icon = WhatsAppGlyph)
            PrimaryButton("Collect", onCollect, Modifier.weight(1f), accent = false, icon = Icons.Rounded.Check)
        }
    }
}


/** Record a payment: find the person, type the amount, review it, then record. Every payment gets this review. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordAnySheet(students: List<StudentWithFees>, members: List<LibraryMember>, t: Long, onMember: (Long) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf<StudentWithFees?>(null) }
    var amount by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Cash") }
    var confirming by remember { mutableStateOf(false) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 18.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val s = pick
            if (s == null) {
                SheetTitle("Record payment", "Find the student or Abhyasika member")
                SearchBox(q, { q = it }, "Search name or mobile")
                val sMatch = students.filter { q.isBlank() || it.name.contains(q, true) || it.mobile.contains(q) }.take(40)
                val mMatch = members.filter { q.isBlank() || it.name.contains(q, true) || it.mobile.contains(q) }.take(40)
                if (sMatch.isNotEmpty()) Text("STUDENTS", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
                sMatch.forEach { st ->
                    val bal = (st.totalFee - st.paid).coerceAtLeast(0)
                    OptionRow(Icons.Rounded.School, Brand.Blue700, st.name, if (bal > 0) "Balance ${rupees(bal)}" else "Fully paid") {
                        pick = st; amount = (if (st.dueNow > 0) st.dueNow else bal).takeIf { it > 0 }?.toString() ?: ""
                    }
                }
                if (mMatch.isNotEmpty()) Text("ABHYASIKA", style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
                mMatch.forEach { m -> OptionRow(Icons.Rounded.EventSeat, Brand.Green600, "${m.name} · Seat ${m.seatNo}", "Opens the member page to renew or collect") { onClose(); onMember(m.id) } }
                if (sMatch.isEmpty() && mMatch.isEmpty()) Text("No one matches", style = MaterialTheme.typography.bodyLarge, color = Brand.Slate500)
            } else {
                val bal = (s.totalFee - s.paid).coerceAtLeast(0)
                val a = amount.toLongOrNull() ?: 0L
                if (!confirming) {
                    SheetTitle("Record payment", "${s.name} · balance ${rupees(bal)}")
                    DigitsField("Amount received", amount, 8, { amount = it }, prefix = "₹ ",
                        supporting = if (a > bal && bal > 0) "More than the balance of ${rupees(bal)}" else "Any amount: part payment or advance",
                        isError = a > bal && bal > 0)
                    Text("Paid by", style = MaterialTheme.typography.labelLarge, color = Brand.Slate500)
                    ModeChoice(mode) { mode = it }
                    PrimaryButton("Review payment", { confirming = true }, Modifier.fillMaxWidth(), enabled = a > 0, icon = Icons.AutoMirrored.Rounded.ArrowForward)
                    SoftButton("Choose someone else", { pick = null; amount = "" }, Modifier.fillMaxWidth())
                } else {
                    SheetTitle("Confirm payment", s.name)
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brand.Slate50).border(1.dp, Brand.Line, RoundedCornerShape(16.dp)).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${rupees(a)} · paid by $mode", style = MaterialTheme.typography.bodyMedium, color = Brand.Slate600)
                        Text(if (a > bal) "${rupees(a - bal)} goes to advance" else "Balance after: ${rupees(bal - a)}",
                            style = MaterialTheme.typography.bodyMedium, color = Brand.Slate600)
                    }
                    PrimaryButton("Yes, record ${rupees(a)}", {
                        scope.launch {
                            val pid = db.students().insertPayment(StudentPayment(studentId = s.id, amount = a, paidOn = t, mode = mode))
                            app.adhyayandesk.telegram.TelegramBot.studentPaid(ctx, s.id, a, mode, pid)
                        }
                        onClose()
                    }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Check,
                        custom = Brush.linearGradient(listOf(Brand.Green600, Brand.Green700)))
                    SoftButton("Back", { confirming = false }, Modifier.fillMaxWidth(), color = Brand.Slate600)
                }
            }
        }
    }
}

/** A person in the due list: tap the name to open them; the two buttons send a reminder, labelled. */
@Composable
internal fun ReminderPerson(name: String, detail: String, late: Boolean, onOpen: () -> Unit, onRemind: () -> Unit, telegramKey: String? = null, onTelegram: (() -> Unit)? = null, sentAt: String? = null) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).border(1.dp, Brand.Line, RoundedCornerShape(14.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
            Text(name, style = MaterialTheme.typography.titleSmall, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.labelMedium, color = if (late) Brand.Amber800 else Brand.Slate500, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sentAt != null) Text("✓ Sent on Telegram · $sentAt", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Brand.Green700)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (telegramKey != null && onTelegram != null) ChannelPill("Telegram", Brand.Telegram, TelegramPlane, onTelegram, Modifier.weight(1f))
            ChannelPill("WhatsApp", Brand.WhatsAppDark, WhatsAppGlyph, onRemind, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ChannelPill(label: String, color: Color, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
    Row(modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
    }
}
