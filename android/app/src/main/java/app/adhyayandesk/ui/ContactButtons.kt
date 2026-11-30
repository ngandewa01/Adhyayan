package app.adhyayandesk.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The Telegram paper plane, drawn as a rounded outline (an icon, so it takes any tint). */
val TelegramPlane: ImageVector by lazy {
    ImageVector.Builder("TelegramPlane", 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes("M21.5 3.5 2.8 10.7c-.8.3-.8 1.4 0 1.7l4.6 1.6 1.8 5.6c.2.7 1.1.9 1.6.3l2.5-2.7 4.7 3.5c.6.4 1.4.1 1.6-.6l3-15c.2-.8-.5-1.4-1.1-1.1zM7.4 14l10.3-8"),
        stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
}

private val whatsAppBubble = "M17 8.5a8.5 8.5 0 0 0-7.3 12.8L8.6 25.4l4.2-1.1A8.5 8.5 0 1 0 17 8.5z"
private val whatsAppHandset = "M13.6 13c.3-.7.9-.7 1.1-.4l.8 1.4c.1.3 0 .6-.3.9-.3.3-.2.6.2 1.2.7 1 1.5 1.5 2.4 1.9.4.2.7 0 .9-.3.3-.4.6-.5.9-.3l1.3.8c.3.3.2.7-.1 1.3-.5.9-1.7 1.3-3 .8-2.6-1-4.5-3-5.2-5.1-.3-.8 0-1.6 1-2.2z"

/** The WhatsApp speech bubble and handset as an icon (no disc), so it takes any tint: white on a green button, green on white. */
val WhatsAppGlyph: ImageVector by lazy {
    ImageVector.Builder("WhatsAppGlyph", 24.dp, 24.dp, 20f, 20f)
        .addGroup(translationX = -7f, translationY = -7f)
        .addPath(addPathNodes(whatsAppBubble), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round)
        .addPath(addPathNodes(whatsAppHandset), fill = SolidColor(Color.Black))
        .clearGroup()
        .build()
}

/** The WhatsApp logo, drawn: a green disc, the white speech bubble and handset. Crisp at any size, with no image behind it. */
@Composable
fun WhatsAppLogo(modifier: Modifier = Modifier) {
    val bubble = remember { PathParser().parsePathString(whatsAppBubble).toPath() }
    val handset = remember { PathParser().parsePathString(whatsAppHandset).toPath() }
    Canvas(modifier) {
        val k = size.minDimension / 34f
        scale(k, k, pivot = Offset.Zero) {
            drawCircle(Brand.WhatsApp, radius = 15.5f, center = Offset(17f, 17f))
            drawPath(bubble, Color.White, style = Stroke(1.8f, join = StrokeJoin.Round))
            drawPath(handset, Color.White)
        }
    }
}

/** The Telegram plane in Telegram blue, on its own. */
@Composable
fun TelegramGlyph(modifier: Modifier = Modifier.size(19.dp), tint: Color = Brand.Telegram) {
    Icon(TelegramPlane, "Telegram", tint = tint, modifier = modifier)
}

/** Copies a mobile number (the 10 digits, no +91 or spaces) to the clipboard. Sits at the end of the Mobile row. */
@Composable
fun CopyButton(number: String, size: Dp = 36.dp) {
    val ctx = LocalContext.current
    Box(Modifier.size(size).clip(CircleShape).background(Brand.Blue100).clickable { Contact.copy(ctx, number) }, Alignment.Center) {
        Icon(Icons.Rounded.ContentCopy, "Copy number", tint = Brand.Blue600, modifier = Modifier.size(17.dp))
    }
}

/** Round Call, WhatsApp and Telegram buttons for cards: one size, one look everywhere. */
@Composable
fun CallCircle(onClick: () -> Unit, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Brand.Blue100).clickable(onClick = onClick), Alignment.Center) {
        Icon(Icons.Rounded.Phone, "Call", tint = Brand.Blue600, modifier = Modifier.size(19.dp))
    }
}

@Composable
fun WhatsAppCircle(onClick: () -> Unit, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).clickable(onClick = onClick), Alignment.Center) { WhatsAppLogo(Modifier.size(size - 4.dp)) }
}

/** [sentToday] adds a small green tick: a reminder already went to this person today. */
@Composable
fun TelegramCircle(onClick: () -> Unit, sentToday: Boolean = false, size: Dp = 40.dp) {
    Box(Modifier.size(size)) {
        Box(Modifier.size(size).clip(CircleShape).background(Brand.Telegram.copy(alpha = 0.13f)).clickable(onClick = onClick), Alignment.Center) { TelegramGlyph() }
        if (sentToday) Box(Modifier.align(Alignment.BottomEnd).size(15.dp).clip(CircleShape).background(Brand.Green600).border(1.5.dp, Color.White, CircleShape), Alignment.Center) {
            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(10.dp))
        }
    }
}
