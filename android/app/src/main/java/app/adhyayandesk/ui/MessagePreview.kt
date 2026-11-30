package app.adhyayandesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Shown before a message goes out through the Telegram bot: who gets it, the message itself (editable), and one send button.
 * Nothing is sent until the button is pressed. [onSend] gets the text as edited, unescaped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelegramPreviewSheet(to: String, text: String, onSend: (String) -> Unit, onClose: () -> Unit, title: String = "Send on Telegram",
                         editable: Boolean = true, note: String = "", skipLabel: String? = null, warning: String? = null) {
    var msg by remember(text) { mutableStateOf(text) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle(title, to)
            if (warning != null) Text(warning, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Amber50).padding(12.dp),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = Brand.Amber700)
            if (editable) Field(msg, { msg = it }, "Message", singleLine = false, minLines = 5)
            else Text(msg, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.Slate50).padding(14.dp), style = MaterialTheme.typography.bodyMedium, color = Brand.Ink)
            PrimaryButton("Send on Telegram", { onSend(msg.trim()); onClose() }, Modifier.fillMaxWidth(), enabled = msg.isNotBlank(),
                icon = TelegramPlane, custom = Brush.linearGradient(listOf(Color(0xFF229ED9), Color(0xFF1C86BB))))
            if (skipLabel != null) SoftButton(skipLabel, onClose, Modifier.fillMaxWidth(), color = Brand.Slate600)
            Text(listOf(note, "Your bot sends this to their Telegram chat.").filter { it.isNotBlank() }.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = Brand.Slate400)
        }
    }
}
