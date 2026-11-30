package app.adhyayandesk.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import app.adhyayandesk.AppSettings
import app.adhyayandesk.data.LibraryMember

/** Turns "1-10, 15, 20-22" into the set of seat numbers. */
fun parseSeats(text: String): Set<Int> = text.split(",", ";").flatMap { part ->
    val p = part.trim()
    val range = Regex("^(\\d+)\\s*[-–to]+\\s*(\\d+)$").find(p)
    when {
        range != null -> { val (a, b) = range.destructured; val x = a.toInt(); val y = b.toInt(); (minOf(x, y)..maxOf(x, y)).toList() }
        p.toIntOrNull() != null -> listOf(p.toInt())
        else -> emptyList()
    }
}.toSet()

/** The two seat types. Fixed: no fees are attached to them. */
const val LEGROOM_KIND = "Extra leg room"
val SEAT_KINDS = listOf("Normal", LEGROOM_KIND)

/** Icon name for a seat type: "LEGROOM" for Extra leg room, otherwise "CHAIR". */
fun iconOfKind(kind: String): String = if (kind == LEGROOM_KIND) "LEGROOM" else "CHAIR"

/** The seat type of a member: the one saved on the member, or else the seat's own type. */
fun kindOfMember(m: LibraryMember): String = m.seatType.takeIf { it in SEAT_KINDS } ?: AppSettings.seatKind(m.seatNo)

/**
 * Seat icon. Extra leg room = the chair with a violet XL tag.
 * A locker adds a small lock badge. Both can appear together.
 */
@Composable
fun SeatIcon(icon: String, tint: Color, size: Dp = 20.dp, badgeBg: Color = Color.White, locker: Boolean = false) {
    val legroom = icon == "LEGROOM"
    Box(Modifier.size(width = size + 8.dp, height = size + if (legroom) 6.dp else 2.dp)) {
        Icon(Icons.Rounded.EventSeat, null, tint = tint, modifier = Modifier.size(size).align(Alignment.TopCenter))
        if (legroom) Box(Modifier.align(Alignment.BottomCenter).clip(RoundedCornerShape(4.dp)).background(Color(0xFF7C3AED)).padding(horizontal = 3.dp)) {
            Text("XL", color = Color.White, fontSize = (size.value * 0.32f).coerceIn(7f, 11f).sp, fontWeight = FontWeight.ExtraBold, lineHeight = (size.value * 0.4f).coerceIn(8f, 13f).sp)
        }
        if (locker || icon == "LOCKER") Box(
            Modifier.align(Alignment.TopEnd).size(size * 0.58f).clip(CircleShape).background(badgeBg).border(1.dp, tint, CircleShape), Alignment.Center,
        ) { Icon(Icons.Rounded.Lock, null, tint = tint, modifier = Modifier.size(size * 0.38f)) }
    }
}
