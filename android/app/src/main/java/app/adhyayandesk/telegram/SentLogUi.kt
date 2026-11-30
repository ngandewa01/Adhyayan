package app.adhyayandesk.telegram

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.ui.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the bot sent and what you sent through it: who, when, the result, and the exact words. */
@Composable
fun SentLogScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val items by SentLog.items.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("today") }
    var opened by remember { mutableStateOf(setOf<Long>()) }
    // messages typed by hand are saved with the person's key only (s12, m3, e5): the names come from the lists
    var names by remember { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(items.size) {
        val db = AppDb.get(ctx)
        names = buildMap {
            db.students().allStudents().forEach { put("s${it.id}", it.name) }
            db.library().allMembers().forEach { put("m${it.id}", it.name) }
            db.enquiries().all().first().forEach { put("e${it.id}", it.name) }
        }
    }
    val today = LocalDate.now().toEpochDay()
    val failed = items.count { !it.ok }
    val shown = items.filter { when (filter) { "today" -> SentLog.day(it.at) == today; "week" -> SentLog.day(it.at) >= today - 6; else -> !it.ok } }
    HeroPage("Sent messages", "What the bot sent, and what you sent through it", onBack = onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Segmented(listOf("today" to "Today", "week" to "7 days", "fail" to if (failed > 0) "Failed $failed" else "Failed"), filter, { filter = it }, Modifier.fillMaxWidth())
            if (shown.isEmpty()) Text("Nothing here yet.", Modifier.padding(vertical = 16.dp), color = Brand.Slate500)
            shown.groupBy { SentLog.day(it.at) }.forEach { (day, list) ->
                Text(dayLabel(day, today), style = MaterialTheme.typography.labelLarge, color = Brand.Slate500, modifier = Modifier.padding(top = 4.dp))
                list.forEach { x ->
                    LogRow(x, x.name.ifBlank { names[x.key] ?: "Someone" }, x.at in opened) { opened = if (x.at in opened) opened - x.at else opened + x.at }
                }
            }
        }
    }
}

private fun dayLabel(day: Long, today: Long): String {
    val d = LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
    return when (day) { today -> "Today · $d"; today - 1 -> "Yesterday · $d"; else -> d }
}

private fun initials(name: String) = name.trim().split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }

@Composable
private fun LogRow(x: SentItem, name: String, open: Boolean, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().softCard(RoundedCornerShape(18.dp), 3.dp).clip(RoundedCornerShape(18.dp))) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(12.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(Brand.Blue100), Alignment.Center) {
                Text(initials(name), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = Brand.Blue700)
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Brand.Ink, maxLines = 1)
                Text(listOf(x.kind, x.note, if (x.auto) "automatic" else "by you").filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = Brand.Slate500)
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusChip(if (x.ok) "Sent" else "Failed", if (x.ok) Tone.Good else Tone.Bad)
                Text(SentLog.timeOf(x.at), style = MaterialTheme.typography.labelSmall, color = Brand.Slate500)
            }
        }
        if (open) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(x.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Saffron50).border(1.dp, Brand.Saffron100, RoundedCornerShape(14.dp)).padding(12.dp),
                style = MaterialTheme.typography.bodyMedium, color = Brand.Ink)
            Text(if (x.ok) "Sent by the bot to ${name.substringBefore(' ')}'s Telegram chat" else x.why,
                style = MaterialTheme.typography.labelMedium, color = if (x.ok) Brand.Slate500 else Brand.Red600)
        }
    }
}
